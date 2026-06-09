package com.example.workflow;

import com.example.workflow.domain.entity.WfAuditLog;
import com.example.workflow.domain.entity.WfInstance;
import com.example.workflow.domain.entity.WfTemplate;
import com.example.workflow.domain.entity.WfTemplateVersion;
import com.example.workflow.dto.request.SaveTemplateRequest;
import com.example.workflow.dto.simulation.*;
import com.example.workflow.mapper.WfAuditLogMapper;
import com.example.workflow.mapper.WfFormDataMapper;
import com.example.workflow.mapper.WfInstanceMapper;
import com.example.workflow.mapper.WfTaskMapper;
import com.example.workflow.service.impl.TemplateServiceImpl;
import com.example.workflow.service.simulation.GraphBuilder;
import com.example.workflow.service.simulation.ProcessGraph;
import com.example.workflow.service.simulation.ProcessSimulationService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 流程模拟引擎集成测试
 */
@SpringBootTest
@ActiveProfiles("test")
class ProcessSimulationServiceTest {

    @Autowired
    private ProcessSimulationService simulationService;

    @Autowired
    private TemplateServiceImpl templateService;

    @Autowired
    private WfInstanceMapper instanceMapper;

    @Autowired
    private WfTaskMapper taskMapper;

    @Autowired
    private WfFormDataMapper formDataMapper;

    @Autowired
    private WfAuditLogMapper auditLogMapper;

    @Autowired
    private GraphBuilder graphBuilder;

    // ========== GraphBuilder 单元测试 ==========

    @Test
    @DisplayName("GraphBuilder-正确解析流程定义")
    void testGraphBuilder_ValidDefinition() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SUPERIOR", "value": ""}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end", "priority": 1}
                ]
            }
            """;

        ProcessGraph graph = graphBuilder.build(processDef);

        assertEquals(3, graph.getAllNodeIds().size());
        assertEquals(2, graph.getAllEdges().size());
        assertNotNull(graph.getNode("start"));
        assertNotNull(graph.getNode("manager"));
        assertNotNull(graph.getNode("end"));
        assertEquals("START", graph.getNode("start").getType());
        assertEquals("APPROVAL", graph.getNode("manager").getType());
        assertEquals("OR_SIGN", graph.getNode("manager").getApprovalType());
        assertEquals("SUPERIOR", graph.getNode("manager").getApproverType());
        assertEquals(1, graph.getOutgoingEdges("start").size());
        assertEquals(1, graph.getOutgoingEdges("manager").size());
    }

    // ========== 单条模拟测试 ==========

    @Test
    @DisplayName("单条模拟-线性流程-到达结束节点")
    void testSimulate_LinearFlow_ReachesEnd() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        SimulationRequest request = new SimulationRequest();
        request.setTemplateId(templateId);
        request.setFormData(Map.of("amount", "3000"));
        request.setSimulatedInitiatorId(1L);
        request.setSimulatedInitiatorDeptId(2L);

        SimulationResponse response = simulationService.simulate(request);

        assertTrue(response.isReachedEnd(), "应到达结束节点");
        assertEquals(3, response.getNodeResults().size(), "应访问3个节点: start, manager, end");
        assertTrue(response.getErrors().isEmpty(), "不应有错误");

        // 验证manager节点的审批人解析
        NodeSimulationResult managerResult = response.getNodeResults().stream()
                .filter(r -> "manager".equals(r.getNodeId()))
                .findFirst().orElseThrow();
        assertEquals("OR_SIGN", managerResult.getApprovalType());
        assertTrue(managerResult.isApproversResolvable());
        assertEquals(1, managerResult.getRequiredApprovalCount());
        assertTrue(managerResult.getPredictedOutcome().contains("OR_SIGN"));
    }

    @Test
    @DisplayName("单条模拟-条件分支-金额小于5000")
    void testSimulate_ConditionalBranch_BelowThreshold() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "finance", "name": "财务审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "3"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "finance",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GTE\\",\\"value\\":\\"5000\\"}",
                     "priority": 1},
                    {"source": "manager", "target": "end",
                     "condition": null, "priority": 2},
                    {"source": "finance", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        // 金额3000 < 5000，应跳过finance直接到end
        SimulationRequest request = new SimulationRequest();
        request.setTemplateId(templateId);
        request.setFormData(Map.of("amount", "3000"));
        request.setSimulatedInitiatorId(1L);
        request.setSimulatedInitiatorDeptId(2L);

        SimulationResponse response = simulationService.simulate(request);

        assertTrue(response.isReachedEnd());
        List<String> visitedNodes = response.getNodeResults().stream()
                .map(NodeSimulationResult::getNodeId)
                .toList();
        assertTrue(visitedNodes.contains("manager"), "应包含manager节点");
        assertFalse(visitedNodes.contains("finance"), "不应包含finance节点");
    }

    @Test
    @DisplayName("单条模拟-条件分支-金额大于等于5000")
    void testSimulate_ConditionalBranch_AboveThreshold() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "finance", "name": "财务审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "3"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "finance",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GTE\\",\\"value\\":\\"5000\\"}",
                     "priority": 1},
                    {"source": "manager", "target": "end",
                     "condition": null, "priority": 2},
                    {"source": "finance", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        // 金额10000 >= 5000，应走finance
        SimulationRequest request = new SimulationRequest();
        request.setTemplateId(templateId);
        request.setFormData(Map.of("amount", "10000"));
        request.setSimulatedInitiatorId(1L);
        request.setSimulatedInitiatorDeptId(2L);

        SimulationResponse response = simulationService.simulate(request);

        assertTrue(response.isReachedEnd());
        List<String> visitedNodes = response.getNodeResults().stream()
                .map(NodeSimulationResult::getNodeId)
                .toList();
        assertTrue(visitedNodes.contains("manager"), "应包含manager节点");
        assertTrue(visitedNodes.contains("finance"), "应包含finance节点");
    }

    @Test
    @DisplayName("单条模拟-会签节点-预测需要全部通过")
    void testSimulate_CountersignNode() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "committee", "name": "委员会审批", "type": "APPROVAL",
                     "approvalType": "COUNTERSIGN",
                     "approver": {"type": "SPECIFIED", "value": "2,3,4"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "committee"},
                    {"source": "committee", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        SimulationRequest request = new SimulationRequest();
        request.setTemplateId(templateId);
        request.setFormData(Map.of());
        request.setSimulatedInitiatorId(1L);

        SimulationResponse response = simulationService.simulate(request);

        assertTrue(response.isReachedEnd());

        NodeSimulationResult committeeResult = response.getNodeResults().stream()
                .filter(r -> "committee".equals(r.getNodeId()))
                .findFirst().orElseThrow();
        assertEquals("COUNTERSIGN", committeeResult.getApprovalType());
        assertEquals(3, committeeResult.getPredictedApproverIds().size());
        assertEquals(3, committeeResult.getRequiredApprovalCount());
        assertTrue(committeeResult.getPredictedOutcome().contains("COUNTERSIGN"));
        assertTrue(committeeResult.getPredictedOutcome().contains("3"));
    }

    @Test
    @DisplayName("单条模拟-不创建真实流程实例")
    void testSimulate_NoRealInstanceCreated() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        // 记录模拟前的实例数量
        long instanceCountBefore = instanceMapper.selectCount(new LambdaQueryWrapper<>());

        SimulationRequest request = new SimulationRequest();
        request.setTemplateId(templateId);
        request.setFormData(Map.of());
        request.setSimulatedInitiatorId(1L);

        simulationService.simulate(request);

        // 验证实例数量未增加
        long instanceCountAfter = instanceMapper.selectCount(new LambdaQueryWrapper<>());
        assertEquals(instanceCountBefore, instanceCountAfter, "模拟不应创建真实流程实例");
    }

    @Test
    @DisplayName("单条模拟-写入审计日志")
    void testSimulate_AuditLogWritten() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        long auditCountBefore = auditLogMapper.selectCount(
                new LambdaQueryWrapper<WfAuditLog>().eq(WfAuditLog::getOperationType, "SIMULATION_RUN"));

        SimulationRequest request = new SimulationRequest();
        request.setTemplateId(templateId);
        request.setFormData(Map.of());
        request.setSimulatedInitiatorId(1L);

        simulationService.simulate(request);

        long auditCountAfter = auditLogMapper.selectCount(
                new LambdaQueryWrapper<WfAuditLog>().eq(WfAuditLog::getOperationType, "SIMULATION_RUN"));
        assertEquals(auditCountBefore + 1, auditCountAfter, "应写入一条审计日志");
    }

    // ========== 错误检测测试 ==========

    @Test
    @DisplayName("错误检测-死路节点")
    void testDetectErrors_DeadEnd() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "deadend", "name": "死路节点", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "3"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end"},
                    {"source": "start", "target": "deadend", "priority": 99}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        // 获取版本ID
        WfTemplate template = templateService.getTemplate(templateId);
        WfTemplateVersion version = templateService.listVersions(templateId).get(0);

        List<SimulationError> errors = simulationService.detectErrors(version.getId());

        boolean hasDeadEnd = errors.stream()
                .anyMatch(e -> "DEAD_END".equals(e.getErrorCode()) && "deadend".equals(e.getNodeId()));
        assertTrue(hasDeadEnd, "应检测到死路节点");
    }

    @Test
    @DisplayName("错误检测-不可达节点")
    void testDetectErrors_UnreachableNode() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "end", "name": "结束", "type": "END"},
                    {"id": "island", "name": "孤岛节点", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "3"}}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);
        List<SimulationError> errors = simulationService.detectErrors(
                templateService.listVersions(templateId).get(0).getId());

        boolean hasUnreachable = errors.stream()
                .anyMatch(e -> "UNREACHABLE_NODE".equals(e.getErrorCode()) && "island".equals(e.getNodeId()));
        assertTrue(hasUnreachable, "应检测到不可达节点");
    }

    @Test
    @DisplayName("错误检测-循环")
    void testDetectErrors_Cycle() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "a", "name": "节点A", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "b", "name": "节点B", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "3"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "a"},
                    {"source": "a", "target": "b"},
                    {"source": "b", "target": "a"},
                    {"source": "b", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);
        List<SimulationError> errors = simulationService.detectErrors(
                templateService.listVersions(templateId).get(0).getId());

        boolean hasCycle = errors.stream()
                .anyMatch(e -> "CYCLE_DETECTED".equals(e.getErrorCode()));
        assertTrue(hasCycle, "应检测到循环");
    }

    @Test
    @DisplayName("单条模拟-所有条件不匹配时报错")
    void testSimulate_NoMatchingEdge() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "finance", "name": "财务审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "3"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "finance",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GTE\\",\\"value\\":\\"10000\\"}",
                     "priority": 1},
                    {"source": "manager", "target": "end",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"LT\\",\\"value\\":\\"1000\\"}",
                     "priority": 2}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        // 金额5000: 不 >= 10000 也不 < 1000, 所有条件不匹配
        SimulationRequest request = new SimulationRequest();
        request.setTemplateId(templateId);
        request.setFormData(Map.of("amount", "5000"));
        request.setSimulatedInitiatorId(1L);

        SimulationResponse response = simulationService.simulate(request);

        assertFalse(response.isReachedEnd());
        boolean hasNoMatch = response.getErrors().stream()
                .anyMatch(e -> "NO_MATCHING_EDGE".equals(e.getErrorCode()));
        assertTrue(hasNoMatch, "应报告无匹配边错误");
    }

    // ========== 批量模拟测试 ==========

    @Test
    @DisplayName("批量模拟-多组数据-聚合统计正确")
    void testBatchSimulate_Aggregation() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "finance", "name": "财务审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "3"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "finance",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GTE\\",\\"value\\":\\"5000\\"}",
                     "priority": 1},
                    {"source": "manager", "target": "end",
                     "condition": null, "priority": 2},
                    {"source": "finance", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        BatchSimulationRequest request = new BatchSimulationRequest();
        request.setTemplateId(templateId);
        request.setFormDataSets(List.of(
                Map.of("amount", "3000"),    // 不走finance
                Map.of("amount", "10000"),   // 走finance
                Map.of("amount", "8000"),    // 走finance
                Map.of("amount", "500")      // 不走finance
        ));
        request.setSimulatedInitiatorId(1L);

        BatchSimulationResponse response = simulationService.batchSimulate(request);

        assertEquals(4, response.getTotalRuns());
        assertEquals(4, response.getSuccessfulRuns());
        assertEquals(0, response.getFailedRuns());
        assertEquals(4, response.getResults().size());

        // manager节点应被所有4次运行访问
        assertEquals(4, response.getNodeVisitFrequency().get("manager"));

        // finance节点应被2次运行访问（10000和8000）
        assertEquals(2, response.getNodeVisitFrequency().get("finance"));

        // 路由变体: manager 节点应指向 finance 和 end 两个不同目标
        Set<String> managerTargets = response.getRoutingVariants().get("manager");
        assertNotNull(managerTargets);
        assertEquals(2, managerTargets.size(), "manager节点应有2个不同的下一节点");
        assertTrue(managerTargets.contains("finance"));
        assertTrue(managerTargets.contains("end"));
    }

    // ========== 模拟隔离测试 ==========

    @Test
    @DisplayName("模拟不落库-不创建真实实例、任务和表单数据")
    void testSimulate_NoRealInstanceOrTaskOrFormDataCreated() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "finance", "name": "财务审批", "type": "APPROVAL",
                     "approvalType": "COUNTERSIGN",
                     "approver": {"type": "SPECIFIED", "value": "3,4"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "finance"},
                    {"source": "finance", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        long instanceCountBefore = instanceMapper.selectCount(new LambdaQueryWrapper<>());
        long taskCountBefore = taskMapper.selectCount(new LambdaQueryWrapper<>());
        long formDataCountBefore = formDataMapper.selectCount(new LambdaQueryWrapper<>());

        SimulationRequest request = new SimulationRequest();
        request.setTemplateId(templateId);
        request.setFormData(Map.of("amount", "8000"));
        request.setSimulatedInitiatorId(1L);
        request.setSimulatedInitiatorDeptId(2L);

        simulationService.simulate(request);

        long instanceCountAfter = instanceMapper.selectCount(new LambdaQueryWrapper<>());
        long taskCountAfter = taskMapper.selectCount(new LambdaQueryWrapper<>());
        long formDataCountAfter = formDataMapper.selectCount(new LambdaQueryWrapper<>());

        assertEquals(instanceCountBefore, instanceCountAfter, "模拟不应创建真实流程实例");
        assertEquals(taskCountBefore, taskCountAfter, "模拟不应创建真实任务");
        assertEquals(formDataCountBefore, formDataCountAfter, "模拟不应创建真实表单数据");
    }

    @Test
    @DisplayName("批量模拟-各运行之间互不污染")
    void testBatchSimulate_RunsAreIndependent() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "finance", "name": "财务审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "3"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "finance",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GTE\\",\\"value\\":\\"5000\\"}",
                     "priority": 1},
                    {"source": "manager", "target": "end",
                     "condition": null, "priority": 2},
                    {"source": "finance", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        BatchSimulationRequest request = new BatchSimulationRequest();
        request.setTemplateId(templateId);
        request.setFormDataSets(List.of(
                Map.of("amount", "3000"),
                Map.of("amount", "10000")
        ));
        request.setSimulatedInitiatorId(1L);

        BatchSimulationResponse response = simulationService.batchSimulate(request);

        SimulationResponse run1 = response.getResults().get(0);
        SimulationResponse run2 = response.getResults().get(1);

        // run1 (amount=3000) 不应包含 finance 节点
        assertFalse(run1.getNodeResults().stream()
                        .anyMatch(n -> "finance".equals(n.getNodeId())),
                "amount=3000 不应走 finance 节点");
        // run2 (amount=10000) 应包含 finance 节点
        assertTrue(run2.getNodeResults().stream()
                        .anyMatch(n -> "finance".equals(n.getNodeId())),
                "amount=10000 应走 finance 节点");

        // 两次运行使用相同的版本ID
        assertEquals(run1.getTemplateVersionId(), run2.getTemplateVersionId(),
                "批量模拟中所有运行应使用相同的模板版本");

        // 验证各自的路径是独立的
        List<String> path1 = run1.getNodeResults().stream()
                .map(NodeSimulationResult::getNodeId).toList();
        List<String> path2 = run2.getNodeResults().stream()
                .map(NodeSimulationResult::getNodeId).toList();
        assertNotEquals(path1, path2, "不同表单数据应产生不同路径");
    }

    @Test
    @DisplayName("批量模拟-版本在模拟期间不漂移")
    void testBatchSimulate_VersionLockedDuringBatch() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        BatchSimulationRequest request = new BatchSimulationRequest();
        request.setTemplateId(templateId);
        request.setFormDataSets(List.of(
                Map.of("amount", "3000"),
                Map.of("amount", "5000"),
                Map.of("amount", "10000")
        ));
        request.setSimulatedInitiatorId(1L);

        BatchSimulationResponse response = simulationService.batchSimulate(request);

        Long expectedVersionId = response.getTemplateVersionId();
        assertNotNull(expectedVersionId);
        for (SimulationResponse result : response.getResults()) {
            assertEquals(expectedVersionId, result.getTemplateVersionId(),
                    "批量模拟中所有运行应使用批次开始时锁定的版本");
        }
    }

    // ========== 辅助方法 ==========

    private Long createAndPublishTemplate(String processDefinition) {
        String templateCode = "SIM_TEST_" + System.currentTimeMillis();
        SaveTemplateRequest saveRequest = new SaveTemplateRequest();
        saveRequest.setTemplateCode(templateCode);
        saveRequest.setTemplateName("模拟测试流程-" + templateCode);
        saveRequest.setProcessDefinition(processDefinition);
        saveRequest.setFormConfig("{}");

        Long templateId = templateService.saveTemplate(saveRequest);
        templateService.publishTemplate(templateId);
        return templateId;
    }
}
