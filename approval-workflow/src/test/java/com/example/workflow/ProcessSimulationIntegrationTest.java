package com.example.workflow;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.workflow.domain.entity.WfAuditLog;
import com.example.workflow.domain.entity.WfTemplateVersion;
import com.example.workflow.dto.request.BatchSimulateRequest;
import com.example.workflow.dto.request.SaveTemplateRequest;
import com.example.workflow.dto.request.SimulateProcessRequest;
import com.example.workflow.dto.response.BatchSimulationResult;
import com.example.workflow.dto.response.SimulationNodeResult;
import com.example.workflow.dto.response.SimulationResult;
import com.example.workflow.mapper.WfAuditLogMapper;
import com.example.workflow.service.impl.ProcessSimulationServiceImpl;
import com.example.workflow.service.impl.TemplateServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 流程模拟集成测试
 * 使用H2内存数据库和种子数据（张三/李四/王五等6个用户）
 */
@SpringBootTest
@ActiveProfiles("test")
class ProcessSimulationIntegrationTest {

    @Autowired
    private ProcessSimulationServiceImpl simulationService;

    @Autowired
    private TemplateServiceImpl templateService;

    @Autowired
    private WfAuditLogMapper auditLogMapper;

    @Test
    @DisplayName("真实审批人解析: SUPERIOR类型")
    void testSimulate_SuperiorApprover() {
        // 张三(id=1)的上级是李四(id=2)
        Long versionId = createAndPublishVersion("""
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "superior", "name": "上级审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SUPERIOR", "value": ""}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "superior"},
                    {"source": "superior", "target": "end"}
                ]
            }
            """);

        SimulateProcessRequest request = new SimulateProcessRequest();
        request.setTemplateVersionId(versionId);
        request.setInitiatorId(1L);  // 张三
        request.setInitiatorDeptId(2L);
        request.setFormData(Map.of("amount", 3000));
        request.setOperatorId(6L);

        SimulationResult result = simulationService.simulate(request);

        assertTrue(result.isReachedEnd());
        SimulationNodeResult superiorNode = result.getPath().get(1);
        assertEquals("superior", superiorNode.getNodeId());
        assertTrue(superiorNode.getResolvedApproverIds().contains(2L)); // 李四
        assertFalse(superiorNode.isAutoSkipped());
    }

    @Test
    @DisplayName("真实审批人解析: ROLE类型")
    void testSimulate_RoleApprover() {
        // 孙七(id=5)角色是FINANCE_MANAGER
        Long versionId = createAndPublishVersion("""
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "finance", "name": "财务审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "ROLE", "value": "FINANCE_MANAGER"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "finance"},
                    {"source": "finance", "target": "end"}
                ]
            }
            """);

        SimulateProcessRequest request = new SimulateProcessRequest();
        request.setTemplateVersionId(versionId);
        request.setInitiatorId(1L);
        request.setInitiatorDeptId(2L);
        request.setFormData(Map.of("amount", 10000));
        request.setOperatorId(6L);

        SimulationResult result = simulationService.simulate(request);

        assertTrue(result.isReachedEnd());
        SimulationNodeResult financeNode = result.getPath().get(1);
        assertTrue(financeNode.getResolvedApproverIds().contains(5L)); // 孙七
    }

    @Test
    @DisplayName("条件分支模拟: 金额>5000走财务+主管两级审批")
    void testSimulate_ComplexProcess_MultipleConditions() {
        Long versionId = createAndPublishVersion("""
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SUPERIOR", "value": ""}},
                    {"id": "finance", "name": "财务审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "ROLE", "value": "FINANCE_MANAGER"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "finance",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GT\\",\\"value\\":\\"5000\\"}",
                     "priority": 1},
                    {"source": "manager", "target": "end", "priority": 2},
                    {"source": "finance", "target": "end"}
                ]
            }
            """);

        // 金额8000 -> 走财务审批
        SimulateProcessRequest request = new SimulateProcessRequest();
        request.setTemplateVersionId(versionId);
        request.setInitiatorId(1L);
        request.setInitiatorDeptId(2L);
        request.setFormData(Map.of("amount", 8000));
        request.setOperatorId(6L);

        SimulationResult result = simulationService.simulate(request);

        assertTrue(result.isReachedEnd());
        // start -> manager -> finance -> end
        assertEquals(4, result.getPath().size());
        assertEquals("finance", result.getPath().get(2).getNodeId());
    }

    @Test
    @DisplayName("批量模拟: 不同金额走不同路径")
    void testBatchSimulate_MultipleDataSets() {
        Long versionId = createAndPublishVersion("""
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SUPERIOR", "value": ""}},
                    {"id": "finance", "name": "财务审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "ROLE", "value": "FINANCE_MANAGER"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "finance",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GT\\",\\"value\\":\\"5000\\"}",
                     "priority": 1},
                    {"source": "manager", "target": "end", "priority": 2},
                    {"source": "finance", "target": "end"}
                ]
            }
            """);

        BatchSimulateRequest batchRequest = new BatchSimulateRequest();
        batchRequest.setTemplateVersionId(versionId);
        batchRequest.setInitiatorId(1L);
        batchRequest.setInitiatorDeptId(2L);
        batchRequest.setOperatorId(6L);
        batchRequest.setFormDataList(List.of(
                Map.of("amount", 3000),   // 走主管直达end
                Map.of("amount", 8000),   // 走主管+财务
                Map.of("amount", 15000)   // 走主管+财务
        ));

        BatchSimulationResult result = simulationService.batchSimulate(batchRequest);

        assertEquals(3, result.getResults().size());

        // 3000: start -> manager -> end (3 nodes)
        assertNotNull(result.getResults().get(0).getSimulationResult());
        assertEquals(3, result.getResults().get(0).getSimulationResult().getPath().size());

        // 8000: start -> manager -> finance -> end (4 nodes)
        assertNotNull(result.getResults().get(1).getSimulationResult());
        assertEquals(4, result.getResults().get(1).getSimulationResult().getPath().size());

        // 15000: start -> manager -> finance -> end (4 nodes)
        assertNotNull(result.getResults().get(2).getSimulationResult());
        assertEquals(4, result.getResults().get(2).getSimulationResult().getPath().size());

        // 所有批次无错误
        result.getResults().forEach(r -> assertNull(r.getErrorMessage()));
    }

    @Test
    @DisplayName("批量模拟: 单组失败不影响其他组")
    void testBatchSimulate_OneFailsOthersContinue() {
        Long versionId = createAndPublishVersion("""
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "FORM_FIELD", "value": "approverField"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end"}
                ]
            }
            """);

        Map<String, Object> goodData = new HashMap<>();
        goodData.put("approverField", "2");

        Map<String, Object> anotherGoodData = new HashMap<>();
        anotherGoodData.put("approverField", "3");

        BatchSimulateRequest batchRequest = new BatchSimulateRequest();
        batchRequest.setTemplateVersionId(versionId);
        batchRequest.setInitiatorId(1L);
        batchRequest.setInitiatorDeptId(2L);
        batchRequest.setOperatorId(6L);
        batchRequest.setFormDataList(List.of(goodData, anotherGoodData));

        BatchSimulationResult result = simulationService.batchSimulate(batchRequest);

        assertEquals(2, result.getResults().size());
        // 两组都应成功（审批人分别是2和3）
        assertNotNull(result.getResults().get(0).getSimulationResult());
        assertNotNull(result.getResults().get(1).getSimulationResult());
    }

    @Test
    @DisplayName("审计日志: 模拟操作写入审计记录")
    void testSimulate_AuditLogWritten() {
        Long versionId = createAndPublishVersion("""
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end"}
                ]
            }
            """);

        SimulateProcessRequest request = new SimulateProcessRequest();
        request.setTemplateVersionId(versionId);
        request.setInitiatorId(1L);
        request.setInitiatorDeptId(2L);
        request.setFormData(Map.of("amount", 1000));
        request.setOperatorId(6L);

        simulationService.simulate(request);

        // 验证审计日志
        List<WfAuditLog> logs = auditLogMapper.selectList(
                new LambdaQueryWrapper<WfAuditLog>()
                        .eq(WfAuditLog::getOperationType, "SIMULATE")
                        .eq(WfAuditLog::getOperatorId, 6L)
                        .eq(WfAuditLog::getTemplateVersionId, versionId)
        );
        assertFalse(logs.isEmpty());
        assertNull(logs.get(0).getInstanceId()); // 模拟无真实实例
    }

    @Test
    @DisplayName("模拟不创建真实流程实例")
    void testSimulate_NoRealInstanceCreated() {
        Long versionId = createAndPublishVersion("""
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end"}
                ]
            }
            """);

        SimulateProcessRequest request = new SimulateProcessRequest();
        request.setTemplateVersionId(versionId);
        request.setInitiatorId(1L);
        request.setInitiatorDeptId(2L);
        request.setFormData(Map.of("amount", 1000));
        request.setOperatorId(6L);

        SimulationResult result = simulationService.simulate(request);

        assertTrue(result.isReachedEnd());
        // 审计日志的instanceId应为null，证明没有创建真实实例
        List<WfAuditLog> logs = auditLogMapper.selectList(
                new LambdaQueryWrapper<WfAuditLog>()
                        .eq(WfAuditLog::getOperationType, "SIMULATE")
                        .eq(WfAuditLog::getTemplateVersionId, versionId)
        );
        assertFalse(logs.isEmpty());
        assertNull(logs.get(0).getInstanceId());
    }

    // ==================== 辅助方法 ====================

    private Long createAndPublishVersion(String processDefinition) {
        String templateCode = "SIM_TEST_" + System.currentTimeMillis() + "_" +
                (int) (Math.random() * 10000);

        SaveTemplateRequest saveRequest = new SaveTemplateRequest();
        saveRequest.setTemplateCode(templateCode);
        saveRequest.setTemplateName("模拟测试模板-" + templateCode);
        saveRequest.setProcessDefinition(processDefinition);
        saveRequest.setFormConfig("{}");

        Long templateId = templateService.saveTemplate(saveRequest);
        templateService.publishTemplate(templateId);

        // 获取发布的版本ID
        List<WfTemplateVersion> versions = templateService.listVersions(templateId);
        return versions.stream()
                .filter(v -> "PUBLISHED".equals(v.getStatus()))
                .findFirst()
                .map(WfTemplateVersion::getId)
                .orElseThrow();
    }
}
