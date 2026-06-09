package com.example.workflow;

import com.example.workflow.domain.entity.WfTemplateVersion;
import com.example.workflow.dto.request.VersionDiffRequest;
import com.example.workflow.dto.response.VersionDiffResult;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * 版本对比测试
 */
@ExtendWith(MockitoExtension.class)
class VersionDiffTest {

    @Mock
    private WfTemplateVersionMapper versionMapper;

    @Mock
    private WfAuditLogMapper auditLogMapper;

    @Mock
    private ApproverResolver approverResolver;

    private ProcessSimulationServiceImpl simulationService;

    @BeforeEach
    void setUp() {
        simulationService = new ProcessSimulationServiceImpl(
                versionMapper, auditLogMapper, new ConditionEvaluator(), approverResolver);
    }

    @Test
    @DisplayName("检测新增节点")
    void testDiff_AddedNode() {
        mockVersionPair(
                // V1: start -> manager -> end
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """,
                // V2: start -> manager -> finance -> end
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "finance", "name": "财务审批", "type": "APPROVAL",
                         "approver": {"type": "ROLE", "value": "FINANCE_MANAGER"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "manager", "target": "finance"},
                        {"source": "finance", "target": "end"}
                    ]
                }
                """
        );

        VersionDiffResult result = doDiff();

        assertEquals(1, result.getAddedNodes().size());
        assertEquals("finance", result.getAddedNodes().get(0).getNodeId());
        assertEquals("财务审批", result.getAddedNodes().get(0).getNodeName());
    }

    @Test
    @DisplayName("检测删除节点")
    void testDiff_RemovedNode() {
        mockVersionPair(
                // V1: start -> manager -> finance -> end
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "finance", "name": "财务审批", "type": "APPROVAL",
                         "approver": {"type": "ROLE", "value": "FINANCE_MANAGER"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "manager", "target": "finance"},
                        {"source": "finance", "target": "end"}
                    ]
                }
                """,
                // V2: start -> manager -> end (finance removed)
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """
        );

        VersionDiffResult result = doDiff();

        assertEquals(1, result.getRemovedNodes().size());
        assertEquals("finance", result.getRemovedNodes().get(0).getNodeId());
    }

    @Test
    @DisplayName("检测修改节点名称")
    void testDiff_ModifiedNodeName() {
        mockVersionPair(
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """,
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "部门经理审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """
        );

        VersionDiffResult result = doDiff();

        assertTrue(result.getAddedNodes().isEmpty());
        assertTrue(result.getRemovedNodes().isEmpty());
        assertFalse(result.getModifiedNodes().isEmpty());

        var mod = result.getModifiedNodes().stream()
                .filter(m -> "name".equals(m.getField())).findFirst().orElse(null);
        assertNotNull(mod);
        assertEquals("manager", mod.getNodeId());
        assertEquals("主管审批", mod.getOldValue());
        assertEquals("部门经理审批", mod.getNewValue());
    }

    @Test
    @DisplayName("检测修改审批人配置")
    void testDiff_ModifiedApproverConfig() {
        mockVersionPair(
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SUPERIOR", "value": ""}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """,
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "ROLE", "value": "MANAGER"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """
        );

        VersionDiffResult result = doDiff();

        var typeMod = result.getModifiedNodes().stream()
                .filter(m -> "approver.type".equals(m.getField())).findFirst().orElse(null);
        assertNotNull(typeMod);
        assertEquals("SUPERIOR", typeMod.getOldValue());
        assertEquals("ROLE", typeMod.getNewValue());
    }

    @Test
    @DisplayName("检测新增边")
    void testDiff_AddedEdge() {
        mockVersionPair(
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """,
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "start", "target": "end", "priority": 2},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """
        );

        VersionDiffResult result = doDiff();

        assertEquals(1, result.getAddedEdges().size());
        assertEquals("start", result.getAddedEdges().get(0).getSource());
        assertEquals("end", result.getAddedEdges().get(0).getTarget());
    }

    @Test
    @DisplayName("检测删除边")
    void testDiff_RemovedEdge() {
        mockVersionPair(
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "start", "target": "end", "priority": 2},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """,
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """
        );

        VersionDiffResult result = doDiff();

        assertEquals(1, result.getRemovedEdges().size());
        assertEquals("start", result.getRemovedEdges().get(0).getSource());
        assertEquals("end", result.getRemovedEdges().get(0).getTarget());
    }

    @Test
    @DisplayName("检测修改边条件")
    void testDiff_ModifiedCondition() {
        mockVersionPair(
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager",
                         "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GT\\",\\"value\\":\\"5000\\"}"},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """,
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager",
                         "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GT\\",\\"value\\":\\"10000\\"}"},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """
        );

        VersionDiffResult result = doDiff();

        assertFalse(result.getModifiedEdges().isEmpty());
        var mod = result.getModifiedEdges().get(0);
        assertEquals("condition", mod.getField());
        assertTrue(mod.getOldValue().contains("5000"));
        assertTrue(mod.getNewValue().contains("10000"));
    }

    @Test
    @DisplayName("检测修改边优先级")
    void testDiff_ModifiedPriority() {
        mockVersionPair(
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager", "priority": 1},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """,
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager", "priority": 5},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """
        );

        VersionDiffResult result = doDiff();

        var mod = result.getModifiedEdges().stream()
                .filter(m -> "priority".equals(m.getField())).findFirst().orElse(null);
        assertNotNull(mod);
        assertEquals("1", mod.getOldValue());
        assertEquals("5", mod.getNewValue());
    }

    @Test
    @DisplayName("完全相同的版本无差异")
    void testDiff_IdenticalVersions() {
        String same = """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "manager", "name": "主管审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "manager"},
                        {"source": "manager", "target": "end"}
                    ]
                }
                """;
        mockVersionPair(same, same);

        VersionDiffResult result = doDiff();

        assertTrue(result.getAddedNodes().isEmpty());
        assertTrue(result.getRemovedNodes().isEmpty());
        assertTrue(result.getModifiedNodes().isEmpty());
        assertTrue(result.getAddedEdges().isEmpty());
        assertTrue(result.getRemovedEdges().isEmpty());
        assertTrue(result.getModifiedEdges().isEmpty());
    }

    @Test
    @DisplayName("完全重写：所有节点被替换")
    void testDiff_CompleteRewrite() {
        mockVersionPair(
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "mgr", "name": "经理审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "2"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "mgr"},
                        {"source": "mgr", "target": "end"}
                    ]
                }
                """,
                """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "director", "name": "总监审批", "type": "APPROVAL",
                         "approver": {"type": "ROLE", "value": "DIRECTOR"}},
                        {"id": "cfo", "name": "CFO审批", "type": "APPROVAL",
                         "approver": {"type": "SPECIFIED", "value": "10"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "director"},
                        {"source": "director", "target": "cfo"},
                        {"source": "cfo", "target": "end"}
                    ]
                }
                """
        );

        VersionDiffResult result = doDiff();

        // mgr removed, director and cfo added
        assertEquals(1, result.getRemovedNodes().size());
        assertEquals("mgr", result.getRemovedNodes().get(0).getNodeId());
        assertEquals(2, result.getAddedNodes().size());
        assertNotNull(result.getSummary());
        assertTrue(result.getSummary().contains("新增2个节点"));
    }

    // ==================== 辅助方法 ====================

    private void mockVersionPair(String sourceProcessDef, String targetProcessDef) {
        WfTemplateVersion sourceVersion = new WfTemplateVersion();
        sourceVersion.setId(1L);
        sourceVersion.setTemplateId(100L);
        sourceVersion.setVersion(1);
        sourceVersion.setProcessDefinition(sourceProcessDef);
        sourceVersion.setFormConfig("{}");
        sourceVersion.setStatus("PUBLISHED");

        WfTemplateVersion targetVersion = new WfTemplateVersion();
        targetVersion.setId(2L);
        targetVersion.setTemplateId(100L);
        targetVersion.setVersion(2);
        targetVersion.setProcessDefinition(targetProcessDef);
        targetVersion.setFormConfig("{}");
        targetVersion.setStatus("PUBLISHED");

        when(versionMapper.selectById(1L)).thenReturn(sourceVersion);
        when(versionMapper.selectById(2L)).thenReturn(targetVersion);
    }

    private VersionDiffResult doDiff() {
        VersionDiffRequest request = new VersionDiffRequest();
        request.setSourceVersionId(1L);
        request.setTargetVersionId(2L);
        request.setOperatorId(6L);
        return simulationService.diffVersions(request);
    }
}
