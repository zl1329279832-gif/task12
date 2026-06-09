package com.example.workflow;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.workflow.domain.entity.WfAuditLog;
import com.example.workflow.domain.entity.WfFormData;
import com.example.workflow.domain.entity.WfInstance;
import com.example.workflow.domain.entity.WfTask;
import com.example.workflow.domain.entity.WfTemplateVersion;
import com.example.workflow.dto.request.SaveTemplateRequest;
import com.example.workflow.dto.simulation.*;
import com.example.workflow.mapper.WfAuditLogMapper;
import com.example.workflow.mapper.WfFormDataMapper;
import com.example.workflow.mapper.WfInstanceMapper;
import com.example.workflow.mapper.WfTaskMapper;
import com.example.workflow.service.impl.TemplateServiceImpl;
import com.example.workflow.service.simulation.ProcessImpactAnalysisService;
import com.example.workflow.service.simulation.ProcessSimulationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 模拟隔离测试
 * 验证模拟链路与真实流转链路的隔离性
 */
@SpringBootTest
@ActiveProfiles("test")
class SimulationIsolationTest {

    @Autowired
    private ProcessSimulationService simulationService;

    @Autowired
    private ProcessImpactAnalysisService impactAnalysisService;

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

    // ========== 模拟不落库 ==========

    @Test
    @DisplayName("模拟不落库-不创建真实实例、任务、表单数据")
    void testSimulationDoesNotPersist() {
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
                    {"source": "manager", "target": "finance",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GTE\\",\\"value\\":\\"5000\\"}",
                     "priority": 1},
                    {"source": "manager", "target": "end", "priority": 2},
                    {"source": "finance", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        // 记录模拟前的各表数量
        long instanceCountBefore = instanceMapper.selectCount(new LambdaQueryWrapper<>());
        long taskCountBefore = taskMapper.selectCount(new LambdaQueryWrapper<>());
        long formDataCountBefore = formDataMapper.selectCount(new LambdaQueryWrapper<>());

        // 执行模拟（高金额走finance路径）
        SimulationRequest request = new SimulationRequest();
        request.setTemplateId(templateId);
        request.setFormData(Map.of("amount", "10000"));
        request.setSimulatedInitiatorId(1L);
        request.setSimulatedInitiatorDeptId(2L);

        SimulationResponse response = simulationService.simulate(request);

        // 验证模拟结果正确
        assertTrue(response.isReachedEnd(), "应到达结束节点");
        List<String> visitedNodes = response.getNodeResults().stream()
                .map(NodeSimulationResult::getNodeId).toList();
        assertTrue(visitedNodes.contains("finance"), "高金额应走finance路径");

        // 验证各表数量未变
        long instanceCountAfter = instanceMapper.selectCount(new LambdaQueryWrapper<>());
        long taskCountAfter = taskMapper.selectCount(new LambdaQueryWrapper<>());
        long formDataCountAfter = formDataMapper.selectCount(new LambdaQueryWrapper<>());

        assertEquals(instanceCountBefore, instanceCountAfter, "模拟不应创建WfInstance");
        assertEquals(taskCountBefore, taskCountAfter, "模拟不应创建WfTask");
        assertEquals(formDataCountBefore, formDataCountAfter, "模拟不应创建WfFormData");
    }

    @Test
    @DisplayName("模拟不落库-批量模拟也不写入真实表")
    void testBatchSimulationDoesNotPersist() {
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

        long instanceCountBefore = instanceMapper.selectCount(new LambdaQueryWrapper<>());
        long taskCountBefore = taskMapper.selectCount(new LambdaQueryWrapper<>());

        BatchSimulationRequest request = new BatchSimulationRequest();
        request.setTemplateId(templateId);
        request.setFormDataSets(List.of(
                Map.of("amount", "1000"),
                Map.of("amount", "5000"),
                Map.of("amount", "10000")
        ));
        request.setSimulatedInitiatorId(1L);

        simulationService.batchSimulate(request);

        assertEquals(instanceCountBefore, instanceMapper.selectCount(new LambdaQueryWrapper<>()),
                "批量模拟不应创建WfInstance");
        assertEquals(taskCountBefore, taskMapper.selectCount(new LambdaQueryWrapper<>()),
                "批量模拟不应创建WfTask");
    }

    // ========== 批量模拟互不污染 ==========

    @Test
    @DisplayName("批量模拟互不污染-不同formData结果独立且路径正确")
    void testBatchSimulationMutualIsolation() {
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
                    {"source": "manager", "target": "end", "priority": 2},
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
                Map.of("amount", "500")      // 不走finance
        ));
        request.setSimulatedInitiatorId(1L);

        BatchSimulationResponse response = simulationService.batchSimulate(request);

        assertEquals(3, response.getTotalRuns());
        assertEquals(3, response.getSuccessfulRuns());
        assertEquals(3, response.getResults().size());

        // 第1条（amount=3000）：不应包含finance
        SimulationResponse r1 = response.getResults().get(0);
        assertTrue(r1.isReachedEnd());
        List<String> path1 = r1.getNodeResults().stream()
                .map(NodeSimulationResult::getNodeId).toList();
        assertFalse(path1.contains("finance"), "amount=3000不应走finance");

        // 第2条（amount=10000）：应包含finance
        SimulationResponse r2 = response.getResults().get(1);
        assertTrue(r2.isReachedEnd());
        List<String> path2 = r2.getNodeResults().stream()
                .map(NodeSimulationResult::getNodeId).toList();
        assertTrue(path2.contains("finance"), "amount=10000应走finance");

        // 第3条（amount=500）：不应包含finance
        SimulationResponse r3 = response.getResults().get(2);
        assertTrue(r3.isReachedEnd());
        List<String> path3 = r3.getNodeResults().stream()
                .map(NodeSimulationResult::getNodeId).toList();
        assertFalse(path3.contains("finance"), "amount=500不应走finance");

        // 聚合统计验证
        assertEquals(3, response.getNodeVisitFrequency().get("manager"), "manager应被3次访问");
        assertEquals(1, response.getNodeVisitFrequency().get("finance"), "finance应被1次访问");

        // 路由变体: manager 应指向 finance 和 end 两个不同目标
        assertEquals(2, response.getRoutingVariants().get("manager").size(),
                "manager节点应有2个路由变体");
    }

    // ========== 模板版本差异节点匹配 ==========

    @Test
    @DisplayName("模板版本差异节点匹配-正确识别新增、删除、修改和未变节点")
    void testVersionDiffNodeMatching() {
        // V1: start → manager → end
        String processDefV1 = """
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

        Long templateId = createAndPublishTemplate(processDefV1);
        List<WfTemplateVersion> versions = templateService.listVersions(templateId);
        Long versionIdA = versions.get(0).getId();

        // V2: start → manager(改名+改审批类型) → finance(新增) → end
        // old_manager节点被删除
        String processDefV2 = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "部门主管审批", "type": "APPROVAL",
                     "approvalType": "COUNTERSIGN",
                     "approver": {"type": "SPECIFIED", "value": "2,3"}},
                    {"id": "finance", "name": "财务审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "5"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "finance"},
                    {"source": "finance", "target": "end"}
                ]
            }
            """;

        publishNewVersion(templateId, processDefV2);
        versions = templateService.listVersions(templateId);
        Long versionIdB = versions.get(0).getId();

        VersionDiffRequest request = new VersionDiffRequest();
        request.setTemplateId(templateId);
        request.setVersionIdA(versionIdA);
        request.setVersionIdB(versionIdB);
        request.setTestFormDataSets(List.of(Map.of("amount", "5000")));
        request.setSimulatedInitiatorId(1L);

        VersionDiffResponse response = impactAnalysisService.diffVersions(request);

        // 结构差异验证
        assertFalse(response.isStructurallyIdentical(), "结构不应相同");

        // 新增节点: finance
        assertEquals(1, response.getAddedNodes().size(), "应有1个新增节点");
        assertEquals("finance", response.getAddedNodes().get(0).getNodeId());
        assertEquals("ADDED", response.getAddedNodes().get(0).getChangeType());

        // 删除节点: 无（start、manager、end在两个版本中都存在）
        assertTrue(response.getRemovedNodes().isEmpty(), "不应有删除节点");

        // 修改节点: manager（name, approvalType, approverValue 变化）
        assertEquals(1, response.getChangedNodes().size(), "应有1个修改节点");
        assertEquals("manager", response.getChangedNodes().get(0).getNodeId());
        List<String> changedProps = response.getChangedNodes().get(0).getChangedProperties();
        assertTrue(changedProps.contains("name"), "应检测到name变更");
        assertTrue(changedProps.contains("approvalType"), "应检测到approvalType变更");
        assertTrue(changedProps.contains("approverValue"), "应检测到approverValue变更");

        // start和end应未改变（不在changedNodes中）
        assertTrue(response.getChangedNodes().stream()
                .noneMatch(n -> "start".equals(n.getNodeId())), "start节点不应有变更");
        assertTrue(response.getChangedNodes().stream()
                .noneMatch(n -> "end".equals(n.getNodeId())), "end节点不应有变更");

        // 行为差异: V1路径 [start, manager, end]，V2路径 [start, manager, finance, end]
        assertFalse(response.getRoutingDiffs().isEmpty(), "应有路由差异");
        RoutingDiffDetail diff = response.getRoutingDiffs().get(0);
        assertFalse(diff.isPathsIdentical(), "路径不应相同（V2多了finance）");
        assertNotNull(diff.getFirstDivergenceNodeId(), "应定位到首个分叉点");
    }

    // ========== 错误条件定位 ==========

    @Test
    @DisplayName("错误条件定位-所有出边不匹配时准确定位到节点和条件")
    void testErrorConditionLocalization() {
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
                    {"id": "director", "name": "总监审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "4"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "finance",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GTE\\",\\"value\\":\\"10000\\"}",
                     "priority": 1},
                    {"source": "manager", "target": "director",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"LT\\",\\"value\\":\\"1000\\"}",
                     "priority": 2},
                    {"source": "finance", "target": "end"},
                    {"source": "director", "target": "end"}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDef);

        // amount=5000: 不 >= 10000 也不 < 1000，所有出边条件均不匹配
        SimulationRequest request = new SimulationRequest();
        request.setTemplateId(templateId);
        request.setFormData(Map.of("amount", "5000"));
        request.setSimulatedInitiatorId(1L);

        SimulationResponse response = simulationService.simulate(request);

        assertFalse(response.isReachedEnd(), "不应到达结束节点");

        // 验证NO_MATCHING_EDGE错误定位到manager节点
        boolean hasNoMatchError = response.getErrors().stream()
                .anyMatch(e -> "NO_MATCHING_EDGE".equals(e.getErrorCode())
                        && "manager".equals(e.getNodeId()));
        assertTrue(hasNoMatchError, "应报告NO_MATCHING_EDGE错误且定位到manager节点");

        // 验证edgePath记录了每条边的匹配结果
        List<EdgeMatchDetail> managerEdges = response.getEdgePath().stream()
                .filter(e -> "manager".equals(e.getSourceNodeId()))
                .toList();
        assertEquals(2, managerEdges.size(), "manager节点应有2条出边记录");
        assertTrue(managerEdges.stream().noneMatch(EdgeMatchDetail::isMatched),
                "所有出边均不应匹配");

        // 验证错误消息包含节点名称
        SimulationError error = response.getErrors().stream()
                .filter(e -> "NO_MATCHING_EDGE".equals(e.getErrorCode()))
                .findFirst().orElseThrow();
        assertTrue(error.getMessage().contains("主管审批"),
                "错误消息应包含节点名称");
    }

    // ========== 辅助方法 ==========

    private Long createAndPublishTemplate(String processDefinition) {
        String templateCode = "ISO_TEST_" + System.currentTimeMillis();
        SaveTemplateRequest saveRequest = new SaveTemplateRequest();
        saveRequest.setTemplateCode(templateCode);
        saveRequest.setTemplateName("隔离测试流程-" + templateCode);
        saveRequest.setProcessDefinition(processDefinition);
        saveRequest.setFormConfig("{}");

        Long templateId = templateService.saveTemplate(saveRequest);
        templateService.publishTemplate(templateId);
        return templateId;
    }

    private void publishNewVersion(Long templateId, String processDefinition) {
        SaveTemplateRequest saveRequest = new SaveTemplateRequest();
        saveRequest.setTemplateId(templateId);
        saveRequest.setTemplateCode("ISO_TEST_UPDATED");
        saveRequest.setTemplateName("隔离测试流程-更新版");
        saveRequest.setProcessDefinition(processDefinition);
        saveRequest.setFormConfig("{}");

        templateService.saveTemplate(saveRequest);
        templateService.publishTemplate(templateId);
    }
}
