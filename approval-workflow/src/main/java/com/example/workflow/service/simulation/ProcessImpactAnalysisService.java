package com.example.workflow.service.simulation;

import com.example.workflow.domain.entity.WfAuditLog;
import com.example.workflow.domain.entity.WfTemplate;
import com.example.workflow.domain.entity.WfTemplateVersion;
import com.example.workflow.dto.simulation.*;
import com.example.workflow.exception.BusinessException;
import com.example.workflow.mapper.WfAuditLogMapper;
import com.example.workflow.mapper.WfTemplateMapper;
import com.example.workflow.mapper.WfTemplateVersionMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 流程影响分析服务
 * 提供版本间的结构差异和行为差异分析
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProcessImpactAnalysisService {

    private final WfTemplateVersionMapper versionMapper;
    private final WfTemplateMapper templateMapper;
    private final WfAuditLogMapper auditLogMapper;
    private final ProcessSimulationService simulationService;
    private final GraphBuilder graphBuilder;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 版本差异分析
     */
    public VersionDiffResponse diffVersions(VersionDiffRequest request) {
        // 1. 加载两个版本
        WfTemplateVersion versionA = versionMapper.selectById(request.getVersionIdA());
        WfTemplateVersion versionB = versionMapper.selectById(request.getVersionIdB());

        if (versionA == null) {
            throw new BusinessException("版本A不存在: " + request.getVersionIdA());
        }
        if (versionB == null) {
            throw new BusinessException("版本B不存在: " + request.getVersionIdB());
        }

        // 2. 构建两个版本的图
        ProcessGraph graphA = graphBuilder.build(versionA.getProcessDefinition());
        ProcessGraph graphB = graphBuilder.build(versionB.getProcessDefinition());

        // 3. 结构差异
        List<NodeDiffDetail> addedNodes = new ArrayList<>();
        List<NodeDiffDetail> removedNodes = new ArrayList<>();
        List<NodeDiffDetail> changedNodes = new ArrayList<>();

        Set<String> nodeIdsA = graphA.getAllNodeIds();
        Set<String> nodeIdsB = graphB.getAllNodeIds();

        // 模糊匹配：为 nodeId 不同但语义相同的节点建立映射
        Map<String, String> fuzzyMatchB2A = buildFuzzyNodeMapping(graphA, graphB, nodeIdsA, nodeIdsB);
        Set<String> fuzzyMatchedA = new HashSet<>(fuzzyMatchB2A.values());

        // 新增节点（排除模糊匹配的）
        for (String nodeId : nodeIdsB) {
            if (!nodeIdsA.contains(nodeId) && !fuzzyMatchB2A.containsKey(nodeId)) {
                ProcessGraph.GraphNode node = graphB.getNode(nodeId);
                addedNodes.add(NodeDiffDetail.builder()
                        .nodeId(nodeId)
                        .nodeName(node.getName())
                        .changeType("ADDED")
                        .propertiesB(node.getProperties())
                        .build());
            }
        }

        // 删除节点（排除模糊匹配的）
        for (String nodeId : nodeIdsA) {
            if (!nodeIdsB.contains(nodeId) && !fuzzyMatchedA.contains(nodeId)) {
                ProcessGraph.GraphNode node = graphA.getNode(nodeId);
                removedNodes.add(NodeDiffDetail.builder()
                        .nodeId(nodeId)
                        .nodeName(node.getName())
                        .changeType("REMOVED")
                        .propertiesA(node.getProperties())
                        .build());
            }
        }

        // 精确匹配的修改节点
        Set<String> commonNodeIds = new HashSet<>(nodeIdsA);
        commonNodeIds.retainAll(nodeIdsB);

        for (String nodeId : commonNodeIds) {
            ProcessGraph.GraphNode nodeA = graphA.getNode(nodeId);
            ProcessGraph.GraphNode nodeB = graphB.getNode(nodeId);

            List<String> changedProps = compareNodeProperties(nodeA, nodeB);
            if (!changedProps.isEmpty()) {
                changedNodes.add(NodeDiffDetail.builder()
                        .nodeId(nodeId)
                        .nodeName(nodeB.getName())
                        .changeType("MODIFIED")
                        .propertiesA(nodeA.getProperties())
                        .propertiesB(nodeB.getProperties())
                        .changedProperties(changedProps)
                        .build());
            }
        }

        // 模糊匹配的修改节点（nodeId 变更）
        for (Map.Entry<String, String> entry : fuzzyMatchB2A.entrySet()) {
            String idB = entry.getKey();
            String idA = entry.getValue();
            ProcessGraph.GraphNode nodeA = graphA.getNode(idA);
            ProcessGraph.GraphNode nodeB = graphB.getNode(idB);

            List<String> changedProps = new ArrayList<>(compareNodeProperties(nodeA, nodeB));
            changedProps.add("nodeId");

            changedNodes.add(NodeDiffDetail.builder()
                    .nodeId(idB)
                    .nodeName(nodeB.getName())
                    .changeType("MODIFIED")
                    .propertiesA(nodeA.getProperties())
                    .propertiesB(nodeB.getProperties())
                    .changedProperties(changedProps)
                    .build());
        }

        // 4. 边差异
        Map<String, ProcessGraph.GraphEdge> edgeMapA = graphA.getAllEdges().stream()
                .collect(Collectors.toMap(ProcessGraph.GraphEdge::getKey, e -> e, (a, b) -> a));
        Map<String, ProcessGraph.GraphEdge> edgeMapB = graphB.getAllEdges().stream()
                .collect(Collectors.toMap(ProcessGraph.GraphEdge::getKey, e -> e, (a, b) -> a));

        List<EdgeDiffDetail> addedEdges = new ArrayList<>();
        List<EdgeDiffDetail> removedEdges = new ArrayList<>();
        List<EdgeDiffDetail> changedEdges = new ArrayList<>();

        // 新增边
        for (Map.Entry<String, ProcessGraph.GraphEdge> entry : edgeMapB.entrySet()) {
            if (!edgeMapA.containsKey(entry.getKey())) {
                ProcessGraph.GraphEdge edge = entry.getValue();
                addedEdges.add(EdgeDiffDetail.builder()
                        .sourceNodeId(edge.getSource())
                        .targetNodeId(edge.getTarget())
                        .changeType("ADDED")
                        .conditionB(edge.getCondition())
                        .priorityB(edge.getPriority())
                        .build());
            }
        }

        // 删除边
        for (Map.Entry<String, ProcessGraph.GraphEdge> entry : edgeMapA.entrySet()) {
            if (!edgeMapB.containsKey(entry.getKey())) {
                ProcessGraph.GraphEdge edge = entry.getValue();
                removedEdges.add(EdgeDiffDetail.builder()
                        .sourceNodeId(edge.getSource())
                        .targetNodeId(edge.getTarget())
                        .changeType("REMOVED")
                        .conditionA(edge.getCondition())
                        .priorityA(edge.getPriority())
                        .build());
            }
        }

        // 修改边
        for (Map.Entry<String, ProcessGraph.GraphEdge> entry : edgeMapA.entrySet()) {
            if (edgeMapB.containsKey(entry.getKey())) {
                ProcessGraph.GraphEdge edgeA = entry.getValue();
                ProcessGraph.GraphEdge edgeB = edgeMapB.get(entry.getKey());

                List<String> changedProps = new ArrayList<>();
                if (!Objects.equals(edgeA.getCondition(), edgeB.getCondition())) {
                    changedProps.add("condition");
                }
                if (edgeA.getPriority() != edgeB.getPriority()) {
                    changedProps.add("priority");
                }

                if (!changedProps.isEmpty()) {
                    changedEdges.add(EdgeDiffDetail.builder()
                            .sourceNodeId(edgeA.getSource())
                            .targetNodeId(edgeA.getTarget())
                            .changeType("MODIFIED")
                            .conditionA(edgeA.getCondition())
                            .conditionB(edgeB.getCondition())
                            .priorityA(edgeA.getPriority())
                            .priorityB(edgeB.getPriority())
                            .changedProperties(changedProps)
                            .build());
                }
            }
        }

        boolean structurallyIdentical = addedNodes.isEmpty() && removedNodes.isEmpty()
                && changedNodes.isEmpty() && addedEdges.isEmpty()
                && removedEdges.isEmpty() && changedEdges.isEmpty();

        // 5. 行为差异（使用测试数据在两个版本上分别模拟）
        List<RoutingDiffDetail> routingDiffs = new ArrayList<>();
        boolean behaviorallyIdentical = true;

        if (request.getTestFormDataSets() != null && !request.getTestFormDataSets().isEmpty()) {
            for (int i = 0; i < request.getTestFormDataSets().size(); i++) {
                Map<String, Object> formData = request.getTestFormDataSets().get(i);

                SimulationRequest reqA = new SimulationRequest();
                reqA.setTemplateId(request.getTemplateId());
                reqA.setTemplateVersionId(request.getVersionIdA());
                reqA.setFormData(formData);
                reqA.setSimulatedInitiatorId(request.getSimulatedInitiatorId());
                reqA.setSimulatedInitiatorDeptId(request.getSimulatedInitiatorDeptId());

                SimulationRequest reqB = new SimulationRequest();
                reqB.setTemplateId(request.getTemplateId());
                reqB.setTemplateVersionId(request.getVersionIdB());
                reqB.setFormData(formData);
                reqB.setSimulatedInitiatorId(request.getSimulatedInitiatorId());
                reqB.setSimulatedInitiatorDeptId(request.getSimulatedInitiatorDeptId());

                SimulationResponse resultA = simulationService.simulate(reqA, false, null, null);
                SimulationResponse resultB = simulationService.simulate(reqB, false, null, null);

                List<String> pathA = extractPath(resultA);
                List<String> pathB = extractPath(resultB);

                boolean pathsIdentical = pathA.equals(pathB);
                if (!pathsIdentical) {
                    behaviorallyIdentical = false;
                }

                String firstDivergence = findFirstDivergence(pathA, pathB);

                routingDiffs.add(RoutingDiffDetail.builder()
                        .formDataIndex(i)
                        .formData(formData)
                        .pathA(pathA)
                        .pathB(pathB)
                        .pathsIdentical(pathsIdentical)
                        .firstDivergenceNodeId(firstDivergence)
                        .build());
            }
        }

        // 6. 审计日志
        saveDiffAuditLog(request, versionA, versionB, structurallyIdentical, behaviorallyIdentical);

        return VersionDiffResponse.builder()
                .templateId(request.getTemplateId())
                .versionIdA(request.getVersionIdA())
                .versionIdB(request.getVersionIdB())
                .versionNumberA(versionA.getVersion())
                .versionNumberB(versionB.getVersion())
                .addedNodes(addedNodes)
                .removedNodes(removedNodes)
                .changedNodes(changedNodes)
                .addedEdges(addedEdges)
                .removedEdges(removedEdges)
                .changedEdges(changedEdges)
                .routingDiffs(routingDiffs)
                .structurallyIdentical(structurallyIdentical)
                .behaviorallyIdentical(behaviorallyIdentical)
                .build();
    }

    // ============ 内部方法 ============

    /**
     * 比较两个节点的属性差异
     */
    private List<String> compareNodeProperties(ProcessGraph.GraphNode nodeA, ProcessGraph.GraphNode nodeB) {
        List<String> changed = new ArrayList<>();

        if (!Objects.equals(nodeA.getName(), nodeB.getName())) {
            changed.add("name");
        }
        if (!Objects.equals(nodeA.getApprovalType(), nodeB.getApprovalType())) {
            changed.add("approvalType");
        }
        if (!Objects.equals(nodeA.getApproverType(), nodeB.getApproverType())) {
            changed.add("approverType");
        }
        if (!Objects.equals(nodeA.getApproverValue(), nodeB.getApproverValue())) {
            changed.add("approverValue");
        }
        if (!Objects.equals(nodeA.getTimeoutHours(), nodeB.getTimeoutHours())) {
            changed.add("timeoutHours");
        }

        return changed;
    }

    /**
     * 从模拟结果中提取路径（有序节点ID列表）
     */
    private List<String> extractPath(SimulationResponse response) {
        if (response.getNodeResults() == null) {
            return List.of();
        }
        return response.getNodeResults().stream()
                .sorted(Comparator.comparingInt(NodeSimulationResult::getOrderInPath))
                .map(NodeSimulationResult::getNodeId)
                .collect(Collectors.toList());
    }

    /**
     * 查找两条路径首次分叉的节点（返回分叉决策的源头节点）
     */
    private String findFirstDivergence(List<String> pathA, List<String> pathB) {
        int minLen = Math.min(pathA.size(), pathB.size());
        for (int i = 0; i < minLen; i++) {
            if (!pathA.get(i).equals(pathB.get(i))) {
                // 返回分叉点的前一个节点（路由决策的源头）
                return i > 0 ? pathA.get(i - 1) : pathA.get(i);
            }
        }
        // 前缀相同但长度不同：分叉发生在较短路径的最后一个节点
        if (pathA.size() != pathB.size() && minLen > 0) {
            return pathA.size() < pathB.size() ? pathA.get(minLen - 1) : pathB.get(minLen - 1);
        }
        return null; // 完全相同
    }

    /**
     * 基于节点名称和类型建立模糊匹配映射
     * 只对 nodeId 不同但属性匹配的节点生效
     * @return Map<nodeIdB, nodeIdA> 的映射
     */
    private Map<String, String> buildFuzzyNodeMapping(ProcessGraph graphA, ProcessGraph graphB,
                                                       Set<String> nodeIdsA, Set<String> nodeIdsB) {
        Map<String, String> mapping = new HashMap<>();

        Set<String> unmatchedA = new HashSet<>(nodeIdsA);
        unmatchedA.removeAll(nodeIdsB);

        Set<String> unmatchedB = new HashSet<>(nodeIdsB);
        unmatchedB.removeAll(nodeIdsA);

        for (String idB : unmatchedB) {
            ProcessGraph.GraphNode nodeB = graphB.getNode(idB);
            String bestMatchA = null;
            int bestScore = 0;

            for (String idA : unmatchedA) {
                ProcessGraph.GraphNode nodeA = graphA.getNode(idA);
                int score = 0;

                // 类型必须相同
                if (!Objects.equals(nodeA.getType(), nodeB.getType())) {
                    continue;
                }
                score += 3;

                // 名称相同得2分
                if (Objects.equals(nodeA.getName(), nodeB.getName())) {
                    score += 2;
                }

                // 审批类型相同得1分
                if (Objects.equals(nodeA.getApprovalType(), nodeB.getApprovalType())) {
                    score += 1;
                }

                if (score > bestScore) {
                    bestScore = score;
                    bestMatchA = idA;
                }
            }

            // 至少需要类型和名称匹配（≥5分）
            if (bestMatchA != null && bestScore >= 5) {
                mapping.put(idB, bestMatchA);
                unmatchedA.remove(bestMatchA);
            }
        }

        return mapping;
    }

    /**
     * 保存版本差异审计日志
     */
    private void saveDiffAuditLog(VersionDiffRequest request, WfTemplateVersion versionA,
                                   WfTemplateVersion versionB, boolean structurallyIdentical,
                                   boolean behaviorallyIdentical) {
        try {
            WfAuditLog auditLog = new WfAuditLog();
            auditLog.setInstanceId(null);
            auditLog.setTemplateId(request.getTemplateId());
            auditLog.setTemplateVersionId(versionB.getId());
            auditLog.setOperatorId(request.getSimulatedInitiatorId());
            auditLog.setOperationType("SIMULATION_DIFF");
            auditLog.setOperationDesc("版本差异分析: v" + versionA.getVersion() + " vs v" + versionB.getVersion());

            auditLog.setRequestParams(objectMapper.writeValueAsString(request));

            Map<String, Object> summary = new HashMap<>();
            summary.put("structurallyIdentical", structurallyIdentical);
            summary.put("behaviorallyIdentical", behaviorallyIdentical);
            auditLog.setResponseResult(objectMapper.writeValueAsString(summary));

            auditLogMapper.insert(auditLog);
        } catch (Exception e) {
            log.warn("保存版本差异审计日志失败", e);
        }
    }
}
