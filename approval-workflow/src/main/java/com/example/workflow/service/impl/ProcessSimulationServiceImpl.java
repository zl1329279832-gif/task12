package com.example.workflow.service.impl;

import com.example.workflow.domain.entity.WfAuditLog;
import com.example.workflow.domain.entity.WfTemplateVersion;
import com.example.workflow.dto.request.BatchSimulateRequest;
import com.example.workflow.dto.request.SimulateProcessRequest;
import com.example.workflow.dto.request.VersionDiffRequest;
import com.example.workflow.dto.response.*;
import com.example.workflow.dto.response.ProcessValidationResult.*;
import com.example.workflow.dto.response.SimulationNodeResult.*;
import com.example.workflow.dto.response.VersionDiffResult.*;
import com.example.workflow.enums.ActionType;
import com.example.workflow.exception.BusinessException;
import com.example.workflow.mapper.WfAuditLogMapper;
import com.example.workflow.mapper.WfTemplateVersionMapper;
import com.example.workflow.service.ApproverResolver;
import com.example.workflow.service.ConditionEvaluator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 流程模拟与影响分析服务
 * 复用 ConditionEvaluator 和 ApproverResolver，不创建真实流程实例
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProcessSimulationServiceImpl {

    private final WfTemplateVersionMapper versionMapper;
    private final WfAuditLogMapper auditLogMapper;
    private final ConditionEvaluator conditionEvaluator;
    private final ApproverResolver approverResolver;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final int MAX_STEPS = 100;

    // ==================== 公共入口方法 ====================

    /**
     * 单次流程模拟
     */
    public SimulationResult simulate(SimulateProcessRequest request) {
        long startTime = System.currentTimeMillis();

        WfTemplateVersion version = loadVersion(request.getTemplateVersionId());
        SimulationResult result = simulateInternal(version, request);
        result.setCostTimeMs(System.currentTimeMillis() - startTime);

        saveSimulationAuditLog(request.getOperatorId(), version,
                ActionType.SIMULATE.getCode(), "流程模拟", request);

        return result;
    }

    /**
     * 批量流程模拟
     */
    public BatchSimulationResult batchSimulate(BatchSimulateRequest request) {
        long startTime = System.currentTimeMillis();

        WfTemplateVersion version = loadVersion(request.getTemplateVersionId());

        BatchSimulationResult batchResult = new BatchSimulationResult();
        List<BatchSimulationResult.SingleRunResult> results = new ArrayList<>();

        for (int i = 0; i < request.getFormDataList().size(); i++) {
            Map<String, Object> formData = request.getFormDataList().get(i);

            BatchSimulationResult.SingleRunResult singleRun = new BatchSimulationResult.SingleRunResult();
            singleRun.setIndex(i);
            singleRun.setFormData(formData);

            try {
                SimulateProcessRequest singleRequest = new SimulateProcessRequest();
                singleRequest.setTemplateVersionId(request.getTemplateVersionId());
                singleRequest.setInitiatorId(request.getInitiatorId());
                singleRequest.setInitiatorDeptId(request.getInitiatorDeptId());
                singleRequest.setFormData(formData);
                singleRequest.setOperatorId(request.getOperatorId());

                singleRun.setSimulationResult(simulateInternal(version, singleRequest));
            } catch (Exception e) {
                log.warn("批量模拟第{}组失败: {}", i, e.getMessage());
                singleRun.setErrorMessage(e.getMessage());
            }

            results.add(singleRun);
        }

        batchResult.setResults(results);
        batchResult.setTotalCostTimeMs(System.currentTimeMillis() - startTime);

        saveSimulationAuditLog(request.getOperatorId(), version,
                ActionType.SIMULATE.getCode(),
                "批量模拟: " + request.getFormDataList().size() + "组数据", request);

        return batchResult;
    }

    /**
     * 版本差异对比
     */
    public VersionDiffResult diffVersions(VersionDiffRequest request) {
        WfTemplateVersion sourceVersion = loadVersion(request.getSourceVersionId());
        WfTemplateVersion targetVersion = loadVersion(request.getTargetVersionId());

        try {
            JsonNode sourceDef = objectMapper.readTree(sourceVersion.getProcessDefinition());
            JsonNode targetDef = objectMapper.readTree(targetVersion.getProcessDefinition());

            VersionDiffResult result = new VersionDiffResult();
            result.setSourceVersionId(request.getSourceVersionId());
            result.setSourceVersion(sourceVersion.getVersion());
            result.setTargetVersionId(request.getTargetVersionId());
            result.setTargetVersion(targetVersion.getVersion());

            diffNodes(sourceDef, targetDef, result);
            diffEdges(sourceDef, targetDef, result);
            result.setSummary(buildDiffSummary(result));

            saveSimulationAuditLog(request.getOperatorId(), sourceVersion,
                    ActionType.VERSION_DIFF.getCode(),
                    "版本对比: v" + sourceVersion.getVersion() + " vs v" + targetVersion.getVersion(),
                    request);

            return result;
        } catch (Exception e) {
            log.error("版本对比失败", e);
            throw new BusinessException("版本对比失败: " + e.getMessage());
        }
    }

    /**
     * 纯验证（不做模拟）
     */
    public ProcessValidationResult validateOnly(SimulateProcessRequest request) {
        WfTemplateVersion version = loadVersion(request.getTemplateVersionId());

        try {
            JsonNode processDef = objectMapper.readTree(version.getProcessDefinition());
            return validateProcess(processDef, request.getFormData());
        } catch (Exception e) {
            log.error("流程验证失败", e);
            throw new BusinessException("流程验证失败: " + e.getMessage());
        }
    }

    // ==================== 内部模拟逻辑 ====================

    /**
     * 内部模拟实现（供单次和批量复用）
     */
    SimulationResult simulateInternal(WfTemplateVersion version, SimulateProcessRequest request) {
        try {
            JsonNode processDef = objectMapper.readTree(version.getProcessDefinition());

            SimulationResult result = new SimulationResult();
            List<SimulationNodeResult> path = walkProcessGraph(
                    processDef, request.getFormData(),
                    request.getInitiatorId(), request.getInitiatorDeptId());

            result.setPath(path);
            result.setTotalNodesTraversed(path.size());
            result.setReachedEnd(path.stream().anyMatch(n -> "END".equals(n.getNodeType())));
            result.setCircularPathDetected(
                    path.size() >= MAX_STEPS || detectCycleInPath(path));
            result.setValidation(validateProcess(processDef, request.getFormData()));

            return result;
        } catch (Exception e) {
            log.error("流程模拟失败", e);
            throw new BusinessException("流程模拟失败: " + e.getMessage());
        }
    }

    /**
     * 遍历流程图，收集每个节点的模拟结果
     */
    List<SimulationNodeResult> walkProcessGraph(JsonNode processDef,
                                                 Map<String, Object> formData,
                                                 Long initiatorId,
                                                 Long initiatorDeptId) {
        List<SimulationNodeResult> path = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>();

        JsonNode startNode = findStartNode(processDef);
        if (startNode == null) {
            throw new BusinessException("流程定义缺少开始节点");
        }

        JsonNode currentNode = startNode;
        int steps = 0;

        while (currentNode != null && steps < MAX_STEPS) {
            steps++;
            String nodeId = currentNode.get("id").asText();
            String nodeType = currentNode.get("type").asText();

            // 环检测：将重复节点也加入path以便上层识别
            if (visited.contains(nodeId)) {
                SimulationNodeResult cycleMarker = buildNodeResult(
                        currentNode, initiatorId, initiatorDeptId, formData);
                path.add(cycleMarker);
                break;
            }
            visited.add(nodeId);

            SimulationNodeResult nodeResult = buildNodeResult(
                    currentNode, initiatorId, initiatorDeptId, formData);
            path.add(nodeResult);

            // END 节点终止
            if ("END".equals(nodeType)) {
                break;
            }

            // 获取下一节点
            NextNodeInfo nextInfo = getNextNodeWithEdge(processDef, nodeId, formData);
            if (nextInfo == null || nextInfo.node == null) {
                break;
            }

            // 记录下一节点的入边信息到下一轮迭代
            // 当前节点的出边信息附加到当前结果
            if (nextInfo.edge != null) {
                EdgeInfo edgeInfo = new EdgeInfo();
                edgeInfo.setSourceNodeId(nodeId);
                edgeInfo.setTargetNodeId(nextInfo.edge.get("target").asText());
                if (nextInfo.edge.has("condition") && !nextInfo.edge.get("condition").isNull()) {
                    edgeInfo.setConditionJson(nextInfo.edge.get("condition").asText());
                }
                edgeInfo.setConditionMatched(true);
                edgeInfo.setPriority(nextInfo.edge.has("priority")
                        ? nextInfo.edge.get("priority").asInt() : null);
                nodeResult.setIncomingEdge(edgeInfo);
            }

            currentNode = nextInfo.node;
        }

        return path;
    }

    /**
     * 构建单个节点的模拟结果
     */
    private SimulationNodeResult buildNodeResult(JsonNode node,
                                                  Long initiatorId,
                                                  Long initiatorDeptId,
                                                  Map<String, Object> formData) {
        SimulationNodeResult result = new SimulationNodeResult();
        result.setNodeId(node.get("id").asText());
        result.setNodeName(node.get("name").asText());
        result.setNodeType(node.get("type").asText());

        if ("APPROVAL".equals(result.getNodeType())) {
            String approvalType = node.has("approvalType")
                    ? node.get("approvalType").asText() : "OR_SIGN";
            result.setApprovalType(approvalType);

            // 解析审批人
            if (node.has("approver")) {
                JsonNode approverNode = node.get("approver");
                String approverType = approverNode.get("type").asText();
                String approverValue = approverNode.get("value").asText();

                ApproverConfig config = new ApproverConfig();
                config.setType(approverType);
                config.setValue(approverValue);
                result.setApproverConfig(config);

                try {
                    List<Long> approverIds = approverResolver.resolve(
                            approverType, approverValue,
                            initiatorId, initiatorDeptId, formData);
                    result.setResolvedApproverIds(approverIds);
                    result.setAutoSkipped(approverIds.isEmpty());
                } catch (Exception e) {
                    log.warn("审批人解析失败: node={}, error={}", result.getNodeId(), e.getMessage());
                    result.setResolvedApproverIds(Collections.emptyList());
                    result.setAutoSkipped(true);
                }
            }

            // 超时时间
            result.setTimeoutTime(LocalDateTime.now().plusHours(48).toString());

            // 审批结果模拟
            result.setPossibleOutcome(buildApprovalOutcome(
                    approvalType, result.getResolvedApproverIds()));
        }

        return result;
    }

    /**
     * 构建审批结果说明
     */
    private ApprovalOutcome buildApprovalOutcome(String approvalType, List<Long> approverIds) {
        ApprovalOutcome outcome = new ApprovalOutcome();
        int count = approverIds != null ? approverIds.size() : 0;

        switch (approvalType) {
            case "OR_SIGN" -> outcome.setOrSignDesc(
                    "或签: " + count + "位审批人, 任意1人通过即可通过");
            case "COUNTERSIGN" -> outcome.setCountersignDesc(
                    "会签: 需全部" + count + "位审批人通过才可通过");
            case "SEQUENTIAL" -> outcome.setSequentialDesc(
                    "依次审批: " + count + "位审批人按顺序逐一审批");
        }

        return outcome;
    }

    // ==================== 流程验证（错误检测） ====================

    /**
     * 验证流程定义
     */
    ProcessValidationResult validateProcess(JsonNode processDef, Map<String, Object> formData) {
        ProcessValidationResult result = new ProcessValidationResult();
        JsonNode edges = processDef.get("edges");
        JsonNode nodes = processDef.get("nodes");

        // 1. 缺失字段检测
        if (edges != null) {
            for (JsonNode edge : edges) {
                if (edge.has("condition") && !edge.get("condition").isNull()) {
                    String conditionJson = edge.get("condition").asText();
                    if (conditionJson != null && !conditionJson.trim().isEmpty()) {
                        Set<String> fields = extractFieldsFromCondition(conditionJson);
                        for (String field : fields) {
                            if (!formData.containsKey(field)) {
                                MissingFieldWarning warning = new MissingFieldWarning();
                                warning.setFieldCode(field);
                                warning.setReferencedInEdge(
                                        edge.get("source").asText() + " -> " + edge.get("target").asText());
                                warning.setConditionJson(conditionJson);
                                result.getMissingFields().add(warning);
                            }
                        }
                    }
                }
            }
        }

        // 2. 不可达节点检测（BFS）
        Set<String> reachable = new HashSet<>();
        JsonNode startNode = findStartNode(processDef);
        if (startNode != null) {
            Queue<String> queue = new LinkedList<>();
            queue.add(startNode.get("id").asText());
            while (!queue.isEmpty()) {
                String currentId = queue.poll();
                if (reachable.contains(currentId)) continue;
                reachable.add(currentId);
                if (edges != null) {
                    for (JsonNode edge : edges) {
                        if (edge.get("source").asText().equals(currentId)) {
                            queue.add(edge.get("target").asText());
                        }
                    }
                }
            }
        }
        if (nodes != null) {
            for (JsonNode node : nodes) {
                String nodeId = node.get("id").asText();
                if (!reachable.contains(nodeId)) {
                    UnreachableNodeWarning warning = new UnreachableNodeWarning();
                    warning.setNodeId(nodeId);
                    warning.setNodeName(node.get("name").asText());
                    warning.setNodeType(node.get("type").asText());
                    result.getUnreachableNodes().add(warning);
                }
            }
        }

        // 3. 死条件检测
        if (edges != null) {
            for (JsonNode edge : edges) {
                if (edge.has("condition") && !edge.get("condition").isNull()) {
                    String conditionJson = edge.get("condition").asText();
                    if (conditionJson != null && !conditionJson.trim().isEmpty()) {
                        try {
                            Set<String> fields = extractFieldsFromCondition(conditionJson);
                            if (!fields.isEmpty() && fields.stream().noneMatch(formData::containsKey)) {
                                DeadConditionWarning warning = new DeadConditionWarning();
                                warning.setEdgeSource(edge.get("source").asText());
                                warning.setEdgeTarget(edge.get("target").asText());
                                warning.setConditionJson(conditionJson);
                                warning.setReason("条件引用的所有字段在表单数据中均不存在");
                                result.getDeadConditions().add(warning);
                            }
                        } catch (Exception e) {
                            DeadConditionWarning warning = new DeadConditionWarning();
                            warning.setEdgeSource(edge.get("source").asText());
                            warning.setEdgeTarget(edge.get("target").asText());
                            warning.setConditionJson(conditionJson);
                            warning.setReason("条件JSON格式错误: " + e.getMessage());
                            result.getDeadConditions().add(warning);
                        }
                    }
                }
            }
        }

        result.setHasWarnings(!result.getMissingFields().isEmpty()
                || !result.getUnreachableNodes().isEmpty()
                || !result.getDeadConditions().isEmpty());

        return result;
    }

    /**
     * 递归提取条件表达式中引用的所有字段
     */
    public Set<String> extractFieldsFromCondition(String conditionJson) {
        Set<String> fields = new HashSet<>();
        try {
            JsonNode condition = objectMapper.readTree(conditionJson);
            extractFieldsRecursive(condition, fields);
        } catch (Exception e) {
            log.warn("解析条件表达式失败: {}", conditionJson);
        }
        return fields;
    }

    private void extractFieldsRecursive(JsonNode condition, Set<String> fields) {
        if (condition.has("logic") && condition.has("conditions")) {
            for (JsonNode sub : condition.get("conditions")) {
                extractFieldsRecursive(sub, fields);
            }
        } else if (condition.has("field")) {
            fields.add(condition.get("field").asText());
        }
    }

    // ==================== 版本差异对比 ====================

    private void diffNodes(JsonNode sourceDef, JsonNode targetDef, VersionDiffResult result) {
        Map<String, JsonNode> sourceNodes = buildNodeMap(sourceDef);
        Map<String, JsonNode> targetNodes = buildNodeMap(targetDef);

        // 新增节点
        for (Map.Entry<String, JsonNode> entry : targetNodes.entrySet()) {
            if (!sourceNodes.containsKey(entry.getKey())) {
                result.getAddedNodes().add(toNodeChange(entry.getValue()));
            }
        }

        // 删除节点
        for (Map.Entry<String, JsonNode> entry : sourceNodes.entrySet()) {
            if (!targetNodes.containsKey(entry.getKey())) {
                result.getRemovedNodes().add(toNodeChange(entry.getValue()));
            }
        }

        // 修改节点
        for (Map.Entry<String, JsonNode> entry : sourceNodes.entrySet()) {
            String nodeId = entry.getKey();
            if (targetNodes.containsKey(nodeId)) {
                compareNodeFields(nodeId, entry.getValue(), targetNodes.get(nodeId),
                        result.getModifiedNodes());
            }
        }
    }

    private void diffEdges(JsonNode sourceDef, JsonNode targetDef, VersionDiffResult result) {
        Map<String, JsonNode> sourceEdges = buildEdgeMap(sourceDef);
        Map<String, JsonNode> targetEdges = buildEdgeMap(targetDef);

        // 新增边
        for (Map.Entry<String, JsonNode> entry : targetEdges.entrySet()) {
            if (!sourceEdges.containsKey(entry.getKey())) {
                result.getAddedEdges().add(toEdgeChange(entry.getValue()));
            }
        }

        // 删除边
        for (Map.Entry<String, JsonNode> entry : sourceEdges.entrySet()) {
            if (!targetEdges.containsKey(entry.getKey())) {
                result.getRemovedEdges().add(toEdgeChange(entry.getValue()));
            }
        }

        // 修改边
        for (Map.Entry<String, JsonNode> entry : sourceEdges.entrySet()) {
            String edgeKey = entry.getKey();
            if (targetEdges.containsKey(edgeKey)) {
                compareEdgeFields(entry.getValue(), targetEdges.get(edgeKey),
                        result.getModifiedEdges());
            }
        }
    }

    private Map<String, JsonNode> buildNodeMap(JsonNode processDef) {
        Map<String, JsonNode> map = new LinkedHashMap<>();
        JsonNode nodes = processDef.get("nodes");
        if (nodes != null) {
            for (JsonNode node : nodes) {
                map.put(node.get("id").asText(), node);
            }
        }
        return map;
    }

    private Map<String, JsonNode> buildEdgeMap(JsonNode processDef) {
        Map<String, JsonNode> map = new LinkedHashMap<>();
        JsonNode edges = processDef.get("edges");
        if (edges != null) {
            for (JsonNode edge : edges) {
                String key = edge.get("source").asText() + "->" + edge.get("target").asText();
                map.put(key, edge);
            }
        }
        return map;
    }

    private NodeChange toNodeChange(JsonNode node) {
        NodeChange change = new NodeChange();
        change.setNodeId(node.get("id").asText());
        change.setNodeName(node.get("name").asText());
        change.setNodeType(node.get("type").asText());
        if (node.has("approvalType")) {
            change.setApprovalType(node.get("approvalType").asText());
        }
        if (node.has("approver")) {
            JsonNode approver = node.get("approver");
            if (approver.has("type")) change.setApproverType(approver.get("type").asText());
            if (approver.has("value")) change.setApproverValue(approver.get("value").asText());
        }
        return change;
    }

    private EdgeChange toEdgeChange(JsonNode edge) {
        EdgeChange change = new EdgeChange();
        change.setSource(edge.get("source").asText());
        change.setTarget(edge.get("target").asText());
        if (edge.has("condition") && !edge.get("condition").isNull()) {
            change.setCondition(edge.get("condition").asText());
        }
        if (edge.has("priority")) {
            change.setPriority(edge.get("priority").asInt());
        }
        return change;
    }

    private void compareNodeFields(String nodeId, JsonNode source, JsonNode target,
                                    List<NodeModification> modifications) {
        compareField(nodeId, "name", source.get("name"), target.get("name"), modifications);
        compareField(nodeId, "type", source.get("type"), target.get("type"), modifications);

        String sourceApprovalType = source.has("approvalType") ? source.get("approvalType").asText() : null;
        String targetApprovalType = target.has("approvalType") ? target.get("approvalType").asText() : null;
        if (!Objects.equals(sourceApprovalType, targetApprovalType)) {
            NodeModification mod = new NodeModification();
            mod.setNodeId(nodeId);
            mod.setField("approvalType");
            mod.setOldValue(sourceApprovalType);
            mod.setNewValue(targetApprovalType);
            modifications.add(mod);
        }

        // 比较审批人配置
        JsonNode sourceApprover = source.has("approver") ? source.get("approver") : null;
        JsonNode targetApprover = target.has("approver") ? target.get("approver") : null;
        if (sourceApprover != null && targetApprover != null) {
            compareField(nodeId, "approver.type",
                    sourceApprover.get("type"), targetApprover.get("type"), modifications);
            compareField(nodeId, "approver.value",
                    sourceApprover.get("value"), targetApprover.get("value"), modifications);
        } else if (sourceApprover == null && targetApprover != null) {
            NodeModification mod = new NodeModification();
            mod.setNodeId(nodeId);
            mod.setField("approver");
            mod.setOldValue(null);
            mod.setNewValue(targetApprover.toString());
            modifications.add(mod);
        } else if (sourceApprover != null) {
            NodeModification mod = new NodeModification();
            mod.setNodeId(nodeId);
            mod.setField("approver");
            mod.setOldValue(sourceApprover.toString());
            mod.setNewValue(null);
            modifications.add(mod);
        }
    }

    private void compareField(String nodeId, String fieldName,
                               JsonNode sourceVal, JsonNode targetVal,
                               List<NodeModification> modifications) {
        String sv = sourceVal != null ? sourceVal.asText() : null;
        String tv = targetVal != null ? targetVal.asText() : null;
        if (!Objects.equals(sv, tv)) {
            NodeModification mod = new NodeModification();
            mod.setNodeId(nodeId);
            mod.setField(fieldName);
            mod.setOldValue(sv);
            mod.setNewValue(tv);
            modifications.add(mod);
        }
    }

    private void compareEdgeFields(JsonNode source, JsonNode target,
                                    List<EdgeModification> modifications) {
        String sourceStr = source.get("source").asText();
        String targetStr = source.get("target").asText();

        // 比较条件
        String sourceCond = (source.has("condition") && !source.get("condition").isNull())
                ? source.get("condition").asText() : null;
        String targetCond = (target.has("condition") && !target.get("condition").isNull())
                ? target.get("condition").asText() : null;
        if (!Objects.equals(sourceCond, targetCond)) {
            EdgeModification mod = new EdgeModification();
            mod.setSource(sourceStr);
            mod.setTarget(targetStr);
            mod.setField("condition");
            mod.setOldValue(sourceCond);
            mod.setNewValue(targetCond);
            modifications.add(mod);
        }

        // 比较优先级
        Integer sourcePri = source.has("priority") ? source.get("priority").asInt() : null;
        Integer targetPri = target.has("priority") ? target.get("priority").asInt() : null;
        if (!Objects.equals(sourcePri, targetPri)) {
            EdgeModification mod = new EdgeModification();
            mod.setSource(sourceStr);
            mod.setTarget(targetStr);
            mod.setField("priority");
            mod.setOldValue(sourcePri != null ? sourcePri.toString() : null);
            mod.setNewValue(targetPri != null ? targetPri.toString() : null);
            modifications.add(mod);
        }
    }

    private String buildDiffSummary(VersionDiffResult result) {
        return String.format("新增%d个节点, 删除%d个节点, 修改%d个节点; 新增%d条边, 删除%d条边, 修改%d条边",
                result.getAddedNodes().size(), result.getRemovedNodes().size(),
                result.getModifiedNodes().size(), result.getAddedEdges().size(),
                result.getRemovedEdges().size(), result.getModifiedEdges().size());
    }

    // ==================== 图辅助方法 ====================

    /**
     * 查找下一节点及匹配的边（复用 WorkflowEngineServiceImpl.getNextNode 逻辑）
     */
    private NextNodeInfo getNextNodeWithEdge(JsonNode processDef, String currentNodeId,
                                              Map<String, Object> formData) {
        JsonNode nodes = processDef.get("nodes");
        JsonNode edges = processDef.get("edges");

        // 收集出边
        List<JsonNode> outEdges = new ArrayList<>();
        for (JsonNode edge : edges) {
            if (edge.get("source").asText().equals(currentNodeId)) {
                outEdges.add(edge);
            }
        }

        if (outEdges.isEmpty()) {
            return null;
        }

        // 按优先级排序
        outEdges.sort((a, b) -> {
            int pa = a.has("priority") ? a.get("priority").asInt() : 999;
            int pb = b.has("priority") ? b.get("priority").asInt() : 999;
            return Integer.compare(pa, pb);
        });

        // 评估条件，选择第一个匹配的边
        for (JsonNode edge : outEdges) {
            String condition = null;
            if (edge.has("condition") && !edge.get("condition").isNull()) {
                condition = edge.get("condition").asText();
            }
            if (conditionEvaluator.evaluate(condition, formData)) {
                String targetNodeId = edge.get("target").asText();
                JsonNode targetNode = findNodeById(processDef, targetNodeId);
                return new NextNodeInfo(targetNode, edge);
            }
        }

        return null;
    }

    private JsonNode findStartNode(JsonNode processDef) {
        JsonNode nodes = processDef.get("nodes");
        if (nodes != null) {
            for (JsonNode node : nodes) {
                if ("START".equals(node.get("type").asText())) {
                    return node;
                }
            }
        }
        return null;
    }

    private JsonNode findNodeById(JsonNode processDef, String nodeId) {
        JsonNode nodes = processDef.get("nodes");
        if (nodes != null) {
            for (JsonNode node : nodes) {
                if (node.get("id").asText().equals(nodeId)) {
                    return node;
                }
            }
        }
        return null;
    }

    private boolean detectCycleInPath(List<SimulationNodeResult> path) {
        Set<String> seen = new HashSet<>();
        for (SimulationNodeResult node : path) {
            if (!seen.add(node.getNodeId())) {
                return true;
            }
        }
        return false;
    }

    // ==================== 辅助方法 ====================

    private WfTemplateVersion loadVersion(Long versionId) {
        WfTemplateVersion version = versionMapper.selectById(versionId);
        if (version == null) {
            throw new BusinessException("模板版本不存在: " + versionId);
        }
        return version;
    }

    private void saveSimulationAuditLog(Long operatorId, WfTemplateVersion version,
                                         String operationType, String operationDesc,
                                         Object requestObj) {
        try {
            WfAuditLog auditLog = new WfAuditLog();
            auditLog.setTemplateId(version.getTemplateId());
            auditLog.setTemplateVersionId(version.getId());
            auditLog.setOperatorId(operatorId);
            auditLog.setOperationType(operationType);
            auditLog.setOperationDesc(operationDesc);
            auditLog.setRequestParams(objectMapper.writeValueAsString(requestObj));
            auditLogMapper.insert(auditLog);
        } catch (Exception e) {
            log.warn("保存模拟审计日志失败", e);
        }
    }

    /**
     * 下一节点信息（包含匹配的边）
     */
    private record NextNodeInfo(JsonNode node, JsonNode edge) {
    }
}
