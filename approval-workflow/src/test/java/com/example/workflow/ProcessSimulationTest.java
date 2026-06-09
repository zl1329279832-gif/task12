package com.example.workflow;

import com.example.workflow.domain.entity.WfTemplateVersion;
import com.example.workflow.dto.request.SimulateProcessRequest;
import com.example.workflow.dto.response.ProcessValidationResult;
import com.example.workflow.dto.response.SimulationNodeResult;
import com.example.workflow.dto.response.SimulationResult;
import com.example.workflow.exception.BusinessException;
import com.example.workflow.mapper.WfAuditLogMapper;
import com.example.workflow.mapper.WfTemplateVersionMapper;
import com.example.workflow.service.ApproverResolver;
import com.example.workflow.service.ConditionEvaluator;
import com.example.workflow.service.impl.ProcessSimulationServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

/**
 * 流程模拟引擎单元测试
 */
@ExtendWith(MockitoExtension.class)
class ProcessSimulationTest {

    @Mock
    private WfTemplateVersionMapper versionMapper;

    @Mock
    private WfAuditLogMapper auditLogMapper;

    @Mock
    private ApproverResolver approverResolver;

    private ProcessSimulationServiceImpl simulationService;

    private final ConditionEvaluator conditionEvaluator = new ConditionEvaluator();

    @BeforeEach
    void setUp() {
        simulationService = new ProcessSimulationServiceImpl(
                versionMapper, auditLogMapper, conditionEvaluator, approverResolver);
    }

    // ==================== 模拟路径测试 ====================

    @Test
    @DisplayName("线性流程: START -> 主管审批 -> END")
    void testSimulate_LinearPath_StartManagerEnd() {
        String processDef = """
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
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);
        when(approverResolver.resolve(eq("SPECIFIED"), eq("2"), anyLong(), any(), any()))
                .thenReturn(List.of(2L));

        SimulateProcessRequest request = buildRequest(1L, Map.of("amount", 3000));
        SimulationResult result = simulationService.simulate(request);

        assertEquals(3, result.getPath().size());
        assertEquals("START", result.getPath().get(0).getNodeType());
        assertEquals("APPROVAL", result.getPath().get(1).getNodeType());
        assertEquals("END", result.getPath().get(2).getNodeType());
        assertTrue(result.isReachedEnd());
        assertFalse(result.isCircularPathDetected());
        assertEquals(3, result.getTotalNodesTraversed());
    }

    @Test
    @DisplayName("条件分支: 金额>5000走财务审批")
    void testSimulate_ConditionalBranch_HighAmount() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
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
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);
        when(approverResolver.resolve(eq("SPECIFIED"), eq("2"), anyLong(), any(), any()))
                .thenReturn(List.of(2L));
        when(approverResolver.resolve(eq("ROLE"), eq("FINANCE_MANAGER"), anyLong(), any(), any()))
                .thenReturn(List.of(5L));

        SimulateProcessRequest request = buildRequest(1L, Map.of("amount", 8000));
        SimulationResult result = simulationService.simulate(request);

        // START -> manager -> finance -> end
        assertEquals(4, result.getPath().size());
        assertTrue(result.isReachedEnd());

        SimulationNodeResult financeNode = result.getPath().get(2);
        assertEquals("finance", financeNode.getNodeId());
        assertEquals(List.of(5L), financeNode.getResolvedApproverIds());
    }

    @Test
    @DisplayName("条件分支: 金额<=5000跳过财务")
    void testSimulate_ConditionalBranch_LowAmount() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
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
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);
        when(approverResolver.resolve(eq("SPECIFIED"), eq("2"), anyLong(), any(), any()))
                .thenReturn(List.of(2L));

        SimulateProcessRequest request = buildRequest(1L, Map.of("amount", 3000));
        SimulationResult result = simulationService.simulate(request);

        // START -> manager -> end（跳过finance）
        assertEquals(3, result.getPath().size());
        assertTrue(result.isReachedEnd());
        assertEquals("end", result.getPath().get(2).getNodeId());
    }

    @Test
    @DisplayName("自动跳过: 审批人为空时自动跳过节点")
    void testSimulate_AutoSkip_EmptyApprovers() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "ROLE", "value": "NON_EXISTENT_ROLE"}},
                    {"id": "backup", "name": "备用审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "backup"},
                    {"source": "backup", "target": "end"}
                ]
            }
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);
        when(approverResolver.resolve(eq("ROLE"), eq("NON_EXISTENT_ROLE"), anyLong(), any(), any()))
                .thenReturn(Collections.emptyList());
        when(approverResolver.resolve(eq("SPECIFIED"), eq("2"), anyLong(), any(), any()))
                .thenReturn(List.of(2L));

        SimulateProcessRequest request = buildRequest(1L, Map.of("amount", 1000));
        SimulationResult result = simulationService.simulate(request);

        // manager节点应标记为autoSkipped
        SimulationNodeResult managerNode = result.getPath().stream()
                .filter(n -> "manager".equals(n.getNodeId())).findFirst().orElse(null);
        assertNotNull(managerNode);
        assertTrue(managerNode.isAutoSkipped());
        assertTrue(result.isReachedEnd());
    }

    @Test
    @DisplayName("循环路径检测")
    void testSimulate_CircularPath_Detected() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "nodeA", "name": "节点A", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "nodeB", "name": "节点B", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "3"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "nodeA"},
                    {"source": "nodeA", "target": "nodeB"},
                    {"source": "nodeB", "target": "nodeA"}
                ]
            }
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);
        when(approverResolver.resolve(anyString(), anyString(), anyLong(), any(), any()))
                .thenReturn(List.of(2L));

        SimulateProcessRequest request = buildRequest(1L, Map.of());
        SimulationResult result = simulationService.simulate(request);

        assertTrue(result.isCircularPathDetected());
        assertFalse(result.isReachedEnd());
    }

    @Test
    @DisplayName("缺少START节点抛出异常")
    void testSimulate_NoStartNode() {
        String processDef = """
            {
                "nodes": [
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "manager", "target": "end"}
                ]
            }
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);

        SimulateProcessRequest request = buildRequest(1L, Map.of());
        assertThrows(BusinessException.class, () -> simulationService.simulate(request));
    }

    // ==================== 审批结果模拟 ====================

    @Test
    @DisplayName("会签结果说明")
    void testSimulate_ApprovalOutcome_Countersign() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "review", "name": "评审", "type": "APPROVAL", "approvalType": "COUNTERSIGN",
                     "approver": {"type": "SPECIFIED", "value": "2,3,4"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "review"},
                    {"source": "review", "target": "end"}
                ]
            }
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);
        when(approverResolver.resolve(eq("SPECIFIED"), eq("2,3,4"), anyLong(), any(), any()))
                .thenReturn(List.of(2L, 3L, 4L));

        SimulateProcessRequest request = buildRequest(1L, Map.of());
        SimulationResult result = simulationService.simulate(request);

        SimulationNodeResult reviewNode = result.getPath().get(1);
        assertEquals("COUNTERSIGN", reviewNode.getApprovalType());
        assertNotNull(reviewNode.getPossibleOutcome().getCountersignDesc());
        assertTrue(reviewNode.getPossibleOutcome().getCountersignDesc().contains("3"));
    }

    @Test
    @DisplayName("或签结果说明")
    void testSimulate_ApprovalOutcome_OrSign() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "review", "name": "评审", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2,3"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "review"},
                    {"source": "review", "target": "end"}
                ]
            }
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);
        when(approverResolver.resolve(eq("SPECIFIED"), eq("2,3"), anyLong(), any(), any()))
                .thenReturn(List.of(2L, 3L));

        SimulateProcessRequest request = buildRequest(1L, Map.of());
        SimulationResult result = simulationService.simulate(request);

        SimulationNodeResult reviewNode = result.getPath().get(1);
        assertEquals("OR_SIGN", reviewNode.getApprovalType());
        assertNotNull(reviewNode.getPossibleOutcome().getOrSignDesc());
        assertTrue(reviewNode.getPossibleOutcome().getOrSignDesc().contains("2"));
    }

    @Test
    @DisplayName("依次审批结果说明")
    void testSimulate_ApprovalOutcome_Sequential() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "review", "name": "评审", "type": "APPROVAL", "approvalType": "SEQUENTIAL",
                     "approver": {"type": "SPECIFIED", "value": "2,3,4"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "review"},
                    {"source": "review", "target": "end"}
                ]
            }
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);
        when(approverResolver.resolve(eq("SPECIFIED"), eq("2,3,4"), anyLong(), any(), any()))
                .thenReturn(List.of(2L, 3L, 4L));

        SimulateProcessRequest request = buildRequest(1L, Map.of());
        SimulationResult result = simulationService.simulate(request);

        SimulationNodeResult reviewNode = result.getPath().get(1);
        assertEquals("SEQUENTIAL", reviewNode.getApprovalType());
        assertNotNull(reviewNode.getPossibleOutcome().getSequentialDesc());
        assertTrue(reviewNode.getPossibleOutcome().getSequentialDesc().contains("3"));
    }

    // ==================== 验证逻辑测试 ====================

    @Test
    @DisplayName("验证: 检测缺失字段")
    void testValidate_MissingField() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GT\\",\\"value\\":\\"5000\\"}"},
                    {"source": "manager", "target": "end"}
                ]
            }
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);

        // formData中没有amount字段
        SimulateProcessRequest request = buildRequest(1L, Map.of("type", "PURCHASE"));
        SimulationResult result = simulationService.simulate(request);

        assertTrue(result.getValidation().isHasWarnings());
        assertFalse(result.getValidation().getMissingFields().isEmpty());
        assertEquals("amount", result.getValidation().getMissingFields().get(0).getFieldCode());
    }

    @Test
    @DisplayName("验证: 检测不可达节点")
    void testValidate_UnreachableNode() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "orphan", "name": "孤立节点", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "3"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end"}
                ]
            }
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);
        when(approverResolver.resolve(anyString(), anyString(), anyLong(), any(), any()))
                .thenReturn(List.of(2L));

        SimulateProcessRequest request = buildRequest(1L, Map.of());
        SimulationResult result = simulationService.simulate(request);

        assertTrue(result.getValidation().isHasWarnings());
        assertFalse(result.getValidation().getUnreachableNodes().isEmpty());
        assertEquals("orphan",
                result.getValidation().getUnreachableNodes().get(0).getNodeId());
    }

    @Test
    @DisplayName("验证: 检测死条件（字段不存在）")
    void testValidate_DeadCondition_MissingFields() {
        String processDef = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager",
                     "condition": "{\\"field\\":\\"nonExistentField\\",\\"operator\\":\\"EQ\\",\\"value\\":\\"YES\\"}"},
                    {"source": "start", "target": "end", "priority": 2}
                ]
            }
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);

        SimulateProcessRequest request = buildRequest(1L, Map.of("amount", 1000));
        SimulationResult result = simulationService.simulate(request);

        assertTrue(result.getValidation().isHasWarnings());
        assertFalse(result.getValidation().getDeadConditions().isEmpty());
    }

    @Test
    @DisplayName("验证: 无警告的正常流程")
    void testValidate_NoWarnings() {
        String processDef = """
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
            """;

        WfTemplateVersion version = mockVersion(1L, processDef);
        when(approverResolver.resolve(anyString(), anyString(), anyLong(), any(), any()))
                .thenReturn(List.of(2L));

        SimulateProcessRequest request = buildRequest(1L, Map.of());
        SimulationResult result = simulationService.simulate(request);

        assertFalse(result.getValidation().isHasWarnings());
        assertTrue(result.getValidation().getMissingFields().isEmpty());
        assertTrue(result.getValidation().getUnreachableNodes().isEmpty());
        assertTrue(result.getValidation().getDeadConditions().isEmpty());
    }

    // ==================== 字段提取测试 ====================

    @Test
    @DisplayName("提取单一条件中的字段")
    void testExtractFields_SimpleCondition() {
        Set<String> fields = simulationService.extractFieldsFromCondition(
                "{\"field\":\"amount\",\"operator\":\"GT\",\"value\":\"5000\"}");

        assertEquals(1, fields.size());
        assertTrue(fields.contains("amount"));
    }

    @Test
    @DisplayName("提取复合条件中的所有字段")
    void testExtractFields_CompoundCondition() {
        String condition = """
            {
                "logic": "AND",
                "conditions": [
                    {"field": "amount", "operator": "GT", "value": "5000"},
                    {"logic": "OR", "conditions": [
                        {"field": "type", "operator": "EQ", "value": "PURCHASE"},
                        {"field": "urgent", "operator": "EQ", "value": "YES"}
                    ]}
                ]
            }
            """;

        Set<String> fields = simulationService.extractFieldsFromCondition(condition);

        assertEquals(3, fields.size());
        assertTrue(fields.containsAll(Set.of("amount", "type", "urgent")));
    }

    // ==================== 辅助方法 ====================

    private WfTemplateVersion mockVersion(Long versionId, String processDefinition) {
        WfTemplateVersion version = new WfTemplateVersion();
        version.setId(versionId);
        version.setTemplateId(100L);
        version.setVersion(1);
        version.setProcessDefinition(processDefinition);
        version.setFormConfig("{}");
        version.setStatus("PUBLISHED");

        when(versionMapper.selectById(versionId)).thenReturn(version);
        return version;
    }

    private SimulateProcessRequest buildRequest(Long versionId, Map<String, Object> formData) {
        SimulateProcessRequest request = new SimulateProcessRequest();
        request.setTemplateVersionId(versionId);
        request.setInitiatorId(1L);
        request.setInitiatorDeptId(2L);
        request.setFormData(new HashMap<>(formData));
        request.setOperatorId(6L);
        return request;
    }
}
