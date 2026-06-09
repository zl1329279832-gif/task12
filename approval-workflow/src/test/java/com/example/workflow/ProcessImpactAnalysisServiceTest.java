package com.example.workflow;

import com.example.workflow.domain.entity.WfAuditLog;
import com.example.workflow.domain.entity.WfTemplateVersion;
import com.example.workflow.dto.request.SaveTemplateRequest;
import com.example.workflow.dto.simulation.*;
import com.example.workflow.mapper.WfAuditLogMapper;
import com.example.workflow.service.impl.TemplateServiceImpl;
import com.example.workflow.service.simulation.ProcessImpactAnalysisService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 版本差异分析集成测试
 */
@SpringBootTest
@ActiveProfiles("test")
class ProcessImpactAnalysisServiceTest {

    @Autowired
    private ProcessImpactAnalysisService impactAnalysisService;

    @Autowired
    private TemplateServiceImpl templateService;

    @Autowired
    private WfAuditLogMapper auditLogMapper;

    @Test
    @DisplayName("版本差异-结构完全相同")
    void testDiffVersions_Identical() {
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
        List<WfTemplateVersion> versions = templateService.listVersions(templateId);
        Long versionIdA = versions.get(0).getId();

        // 发布相同内容的V2
        publishNewVersion(templateId, processDef);
        versions = templateService.listVersions(templateId);
        Long versionIdB = versions.get(0).getId();

        VersionDiffRequest request = new VersionDiffRequest();
        request.setTemplateId(templateId);
        request.setVersionIdA(versionIdA);
        request.setVersionIdB(versionIdB);

        VersionDiffResponse response = impactAnalysisService.diffVersions(request);

        assertTrue(response.isStructurallyIdentical(), "结构应完全相同");
        assertTrue(response.isBehaviorallyIdentical(), "无测试数据时行为应相同");
        assertTrue(response.getAddedNodes().isEmpty());
        assertTrue(response.getRemovedNodes().isEmpty());
        assertTrue(response.getChangedNodes().isEmpty());
        assertTrue(response.getAddedEdges().isEmpty());
        assertTrue(response.getRemovedEdges().isEmpty());
        assertTrue(response.getChangedEdges().isEmpty());
    }

    @Test
    @DisplayName("版本差异-新增节点")
    void testDiffVersions_AddedNode() {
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

        // V2 新增finance节点
        String processDefV2 = """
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

        VersionDiffResponse response = impactAnalysisService.diffVersions(request);

        assertFalse(response.isStructurallyIdentical(), "结构不应相同");
        assertFalse(response.getAddedNodes().isEmpty(), "应有新增节点");
        assertEquals(1, response.getAddedNodes().size());
        assertEquals("finance", response.getAddedNodes().get(0).getNodeId());
        assertEquals("ADDED", response.getAddedNodes().get(0).getChangeType());
    }

    @Test
    @DisplayName("版本差异-修改条件")
    void testDiffVersions_ChangedCondition() {
        String processDefV1 = """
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
                    {"source": "manager", "target": "end", "priority": 2}
                ]
            }
            """;

        Long templateId = createAndPublishTemplate(processDefV1);
        List<WfTemplateVersion> versions = templateService.listVersions(templateId);
        Long versionIdA = versions.get(0).getId();

        // V2 修改条件阈值从5000改为10000
        String processDefV2 = """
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
                    {"source": "manager", "target": "end", "priority": 2}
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

        // 带行为对比测试数据
        request.setTestFormDataSets(List.of(
                Map.of("amount", "8000")   // V1走finance, V2不走finance
        ));
        request.setSimulatedInitiatorId(1L);

        VersionDiffResponse response = impactAnalysisService.diffVersions(request);

        assertFalse(response.isStructurallyIdentical(), "结构不应相同（条件变了）");
        assertFalse(response.getChangedEdges().isEmpty(), "应有修改的边");
        assertTrue(response.getChangedEdges().stream()
                .anyMatch(e -> e.getChangedProperties().contains("condition")));

        // 行为差异: amount=8000 在V1走finance，V2不走
        assertFalse(response.getRoutingDiffs().isEmpty(), "应有路由差异");
        RoutingDiffDetail routingDiff = response.getRoutingDiffs().get(0);
        assertFalse(routingDiff.isPathsIdentical(), "路径不应相同");
        assertNotNull(routingDiff.getFirstDivergenceNodeId(), "应有分叉点");
    }

    @Test
    @DisplayName("版本差异-修改审批人规则")
    void testDiffVersions_ChangedApproverRule() {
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

        // V2 修改审批人规则和审批类型
        String processDefV2 = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管会签", "type": "APPROVAL",
                     "approvalType": "COUNTERSIGN",
                     "approver": {"type": "SPECIFIED", "value": "2,3"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end"}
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

        VersionDiffResponse response = impactAnalysisService.diffVersions(request);

        assertFalse(response.isStructurallyIdentical(), "结构不应相同");
        assertFalse(response.getChangedNodes().isEmpty(), "应有修改的节点");

        var managerDiff = response.getChangedNodes().stream()
                .filter(n -> "manager".equals(n.getNodeId()))
                .findFirst();
        assertTrue(managerDiff.isPresent(), "manager节点应有变更");
        assertTrue(managerDiff.get().getChangedProperties().contains("approvalType"), "应检测到approvalType变更");
        assertTrue(managerDiff.get().getChangedProperties().contains("approverValue"), "应检测到approverValue变更");
    }

    @Test
    @DisplayName("版本差异-行为相同（不同结构但路径一致）")
    void testDiffVersions_BehaviorallyIdentical() {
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

        // V2 仅修改名称，不影响路由
        String processDefV2 = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "部门主管审批", "type": "APPROVAL",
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

        assertFalse(response.isStructurallyIdentical(), "结构不应相同（名称变了）");
        assertTrue(response.isBehaviorallyIdentical(), "行为应相同（路径一致）");
    }

    // ========== 模拟隔离与节点匹配测试 ==========

    @Test
    @DisplayName("版本差异-nodeId变更但语义相同应报告为修改")
    void testDiffVersions_NodeIdChanged_FuzzyMatch() {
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

        // V2: 设计器重新生成了 nodeId，但名称和类型相同
        String processDefV2 = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "node_001", "name": "主管审批", "type": "APPROVAL",
                     "approvalType": "OR_SIGN",
                     "approver": {"type": "SPECIFIED", "value": "2"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "node_001"},
                    {"source": "node_001", "target": "end"}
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

        VersionDiffResponse response = impactAnalysisService.diffVersions(request);

        // 不应报告新增或删除节点
        assertTrue(response.getAddedNodes().isEmpty(),
                "语义相同的节点不应被报告为新增");
        assertTrue(response.getRemovedNodes().isEmpty(),
                "语义相同的节点不应被报告为删除");
        // 应报告为修改节点（nodeId变更）
        assertTrue(response.getChangedNodes().stream()
                        .anyMatch(n -> "node_001".equals(n.getNodeId())
                                && n.getChangedProperties().contains("nodeId")),
                "nodeId变更应被报告为节点修改");
    }

    @Test
    @DisplayName("版本差异-diff过程不产生多余的SIMULATION_RUN审计日志")
    void testDiffVersions_NoExtraSimulationRunAuditLogs() {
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

        String processDefV2 = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "部门主管审批", "type": "APPROVAL",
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

        publishNewVersion(templateId, processDefV2);
        versions = templateService.listVersions(templateId);
        Long versionIdB = versions.get(0).getId();

        long simRunLogsBefore = auditLogMapper.selectCount(
                new LambdaQueryWrapper<WfAuditLog>()
                        .eq(WfAuditLog::getOperationType, "SIMULATION_RUN"));

        VersionDiffRequest request = new VersionDiffRequest();
        request.setTemplateId(templateId);
        request.setVersionIdA(versionIdA);
        request.setVersionIdB(versionIdB);
        request.setTestFormDataSets(List.of(
                Map.of("amount", "3000"),
                Map.of("amount", "10000")
        ));
        request.setSimulatedInitiatorId(1L);

        impactAnalysisService.diffVersions(request);

        long simRunLogsAfter = auditLogMapper.selectCount(
                new LambdaQueryWrapper<WfAuditLog>()
                        .eq(WfAuditLog::getOperationType, "SIMULATION_RUN"));

        assertEquals(simRunLogsBefore, simRunLogsAfter,
                "版本差异分析中的模拟运行不应产生SIMULATION_RUN审计日志");
    }

    // ========== 辅助方法 ==========

    private Long createAndPublishTemplate(String processDefinition) {
        String templateCode = "DIFF_TEST_" + System.currentTimeMillis();
        SaveTemplateRequest saveRequest = new SaveTemplateRequest();
        saveRequest.setTemplateCode(templateCode);
        saveRequest.setTemplateName("差异测试流程-" + templateCode);
        saveRequest.setProcessDefinition(processDefinition);
        saveRequest.setFormConfig("{}");

        Long templateId = templateService.saveTemplate(saveRequest);
        templateService.publishTemplate(templateId);
        return templateId;
    }

    private void publishNewVersion(Long templateId, String processDefinition) {
        SaveTemplateRequest saveRequest = new SaveTemplateRequest();
        saveRequest.setTemplateId(templateId);
        saveRequest.setTemplateCode("DIFF_TEST_UPDATED");
        saveRequest.setTemplateName("差异测试流程-更新版");
        saveRequest.setProcessDefinition(processDefinition);
        saveRequest.setFormConfig("{}");

        templateService.saveTemplate(saveRequest);
        templateService.publishTemplate(templateId);
    }
}
