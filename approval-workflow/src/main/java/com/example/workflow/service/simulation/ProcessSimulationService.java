package com.example.workflow.service.simulation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.workflow.domain.entity.WfAuditLog;
import com.example.workflow.domain.entity.WfTemplate;
import com.example.workflow.domain.entity.WfTemplateVersion;
import com.example.workflow.dto.simulation.*;
import com.example.workflow.exception.BusinessException;
import com.example.workflow.mapper.WfAuditLogMapper;
import com.example.workflow.mapper.WfTemplateMapper;
import com.example.workflow.mapper.WfTemplateVersionMapper;
import com.example.workflow.service.ApproverResolver;
import com.example.workflow.service.ConditionEvaluator;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 流程模拟引擎
 * 复用ConditionEvaluator和ApproverResolver，不创建真实流程实例
 *
 * 隔离约束：
 * - 本服务仅注入只读用途的 Mapper（templateMapper, versionMapper）和审计日志 Mapper
 * - 不注入 WfInstanceMapper, WfTaskMapper, WfFormDataMapper
 * - 不注入 RedisTemplate
 * - 通过 ApproverResolver 读取组织架构数据（只读操作）
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProcessSimulationService {

    private final WfTemplateMapper templateMapper;
    private final WfTemplateVersionMapper versionMapper;
    private final WfAuditLogMapper auditLogMapper;
    private final ConditionEvaluator conditionEvaluator;
    private final ApproverResolver approverResolver;
    private final GraphBuilder graphBuilder;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final long DEFAULT_TIMEOUT_HOURS = 48;

    /**
     * 单条模拟（公共入口，写审计日志）
     */
    public SimulationResponse simulate(SimulationRequest request) {
        return simulate(request, true, null, null);
    }

    /**
     * 单条模拟（包级可见，支持审计日志控制和预解析版本）
     */
    SimulationResponse simulate(SimulationRequest request, boolean writeAuditLog,
                                WfTemplateVersion preResolvedVersion, WfTemplate preResolvedTemplate) {
        long startTime = System.currentTimeMillis();

        // 1. 解析模板版本（优先使用预解析的对象）
        WfTemplateVersion version = preResolvedVersion != null
                ? preResolvedVersion
                : resolveVersion(request.getTemplateId(), request.getTemplateVersionId());
        WfTemplate template = preResolvedTemplate != null
                ? preResolvedTemplate
                : templateMapper.selectById(request.getTemplateId());

        // 2. 构建图
        ProcessGraph graph = graphBuilder.build(version.getProcessDefinition());

        List<SimulationError> errors = new ArrayList<>();
        List<SimulationError> warnings = new ArrayList<>();
        List<NodeSimulationResult> nodeResults = new ArrayList<>();
        List<EdgeMatchDetail> edgePath = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>();
        boolean reachedEnd = false;

        // 3. 静态预检
        List<SimulationError> staticErrors = detectStaticErrors(graph);
        for (SimulationError e : staticErrors) {
            if ("ERROR".equals(e.getSeverity())) {
                errors.add(e);
            } else {
                warnings.add(e);
            }
        }

        // 4. 查找START节点
        Optional<ProcessGraph.GraphNode> startOpt = graph.findNodeByType("START");
        if (startOpt.isEmpty()) {
            return buildErrorResponse(request, version, template, errors, warnings, startTime);
        }

        // 5. 遍历图
        ProcessGraph.GraphNode currentNode = startOpt.get();
        int order = 0;

        while (currentNode != null) {
            // 循环检测
            if (visited.contains(currentNode.getId())) {
                errors.add(SimulationError.builder()
                        .severity("ERROR")
                        .errorCode("CYCLE_DETECTED")
                        .nodeId(currentNode.getId())
                        .message("检测到循环: 节点 " + currentNode.getId() + " 已被访问过")
                        .build());
                break;
            }
            visited.add(currentNode.getId());

            // 处理当前节点
            NodeSimulationResult nodeResult = processNode(currentNode, request, order++);
            nodeResults.add(nodeResult);

            // 如果是END节点，结束
            if ("END".equals(currentNode.getType())) {
                reachedEnd = true;
                break;
            }

            // 查找出边并路由
            List<ProcessGraph.GraphEdge> outEdges = new ArrayList<>(graph.getOutgoingEdges(currentNode.getId()));
            if (outEdges.isEmpty()) {
                errors.add(SimulationError.builder()
                        .severity("ERROR")
                        .errorCode("DEAD_END")
                        .nodeId(currentNode.getId())
                        .message("非END节点无出边: " + currentNode.getName())
                        .build());
                break;
            }

            // 按优先级排序
            outEdges.sort(Comparator.comparingInt(ProcessGraph.GraphEdge::getPriority));

            // 评估条件（使用 evaluateWithDetail 提供详细错误定位）
            ProcessGraph.GraphEdge matchedEdge = null;
            for (ProcessGraph.GraphEdge edge : outEdges) {
                String condition = edge.getCondition();
                boolean matched;
                String reason;

                if (condition == null || condition.trim().isEmpty()) {
                    matched = true;
                    reason = "无条件边（默认路径）";
                } else {
                    ConditionEvaluator.EvaluationResult evalResult =
                            conditionEvaluator.evaluateWithDetail(condition, request.getFormData());
                    matched = evalResult.isMatched();

                    if (matched) {
                        reason = "条件匹配";
                    } else {
                        reason = "条件不匹配";
                        if (evalResult.getFailureField() != null) {
                            reason += String.format(" [字段:%s, 操作符:%s, 字段值:%s, 条件值:%s, 原因:%s]",
                                    evalResult.getFailureField(),
                                    evalResult.getFailureOperator(),
                                    evalResult.getFailureFieldValue(),
                                    evalResult.getFailureCondValue(),
                                    evalResult.getFailureReason());
                        }
                    }
                }

                edgePath.add(EdgeMatchDetail.builder()
                        .sourceNodeId(edge.getSource())
                        .targetNodeId(edge.getTarget())
                        .priority(edge.getPriority())
                        .conditionJson(condition)
                        .matched(matched)
                        .matchReason(reason)
                        .build());

                if (matched) {
                    matchedEdge = edge;
                    break;
                }
            }

            if (matchedEdge == null) {
                final ProcessGraph.GraphNode failedNode = currentNode;
                Map<String, Object> errorContext = new LinkedHashMap<>();
                errorContext.put("nodeId", failedNode.getId());
                errorContext.put("nodeName", failedNode.getName());
                errorContext.put("formData", request.getFormData());
                errorContext.put("evaluatedEdges", edgePath.stream()
                        .filter(e -> e.getSourceNodeId().equals(failedNode.getId()))
                        .map(e -> Map.of(
                                "target", e.getTargetNodeId(),
                                "condition", e.getConditionJson() != null ? e.getConditionJson() : "null",
                                "reason", e.getMatchReason()
                        ))
                        .collect(Collectors.toList()));

                errors.add(SimulationError.builder()
                        .severity("ERROR")
                        .errorCode("NO_MATCHING_EDGE")
                        .nodeId(currentNode.getId())
                        .message("所有出边条件均不匹配: " + currentNode.getName())
                        .context(errorContext)
                        .build());
                break;
            }

            currentNode = graph.getNode(matchedEdge.getTarget());
            if (currentNode == null) {
                errors.add(SimulationError.builder()
                        .severity("ERROR")
                        .errorCode("DANGLING_EDGE")
                        .nodeId(matchedEdge.getTarget())
                        .message("边的目标节点不存在: " + matchedEdge.getTarget())
                        .build());
                break;
            }
        }

        // 6. 不可达节点检测
        Set<String> unreachable = new HashSet<>(graph.getAllNodeIds());
        unreachable.removeAll(visited);
        for (String nodeId : unreachable) {
            ProcessGraph.GraphNode node = graph.getNode(nodeId);
            if (!"END".equals(node.getType())) {
                warnings.add(SimulationError.builder()
                        .severity("WARNING")
                        .errorCode("UNREACHABLE_NODE")
                        .nodeId(nodeId)
                        .message("不可达节点: " + node.getName())
                        .build());
            }
        }

        // 7. 审计日志（仅在 writeAuditLog=true 时写入）
        if (writeAuditLog) {
            saveSimulationAuditLog(request, version, template, nodeResults, errors, startTime);
        }

        return SimulationResponse.builder()
                .templateId(request.getTemplateId())
                .templateVersionId(version.getId())
                .versionNumber(version.getVersion())
                .nodeResults(nodeResults)
                .edgePath(edgePath)
                .errors(errors)
                .warnings(warnings)
                .reachedEnd(reachedEnd)
                .totalNodesVisited(visited.size())
                .simulationTimeMs(System.currentTimeMillis() - startTime)
                .build();
    }

    /**
     * 批量模拟（预解析版本，所有运行共享同一版本快照）
     */
    public BatchSimulationResponse batchSimulate(BatchSimulationRequest request) {
        // 预解析版本和模板（一次性查询，批量共享，避免版本漂移）
        WfTemplateVersion version = resolveVersion(request.getTemplateId(), request.getTemplateVersionId());
        WfTemplate template = templateMapper.selectById(request.getTemplateId());

        List<SimulationResponse> results = new ArrayList<>();
        for (Map<String, Object> formData : request.getFormDataSets()) {
            SimulationRequest singleReq = new SimulationRequest();
            singleReq.setTemplateId(request.getTemplateId());
            singleReq.setTemplateVersionId(version.getId());
            singleReq.setFormData(formData);
            singleReq.setSimulatedInitiatorId(request.getSimulatedInitiatorId());
            singleReq.setSimulatedInitiatorDeptId(request.getSimulatedInitiatorDeptId());

            try {
                results.add(simulate(singleReq, true, version, template));
            } catch (Exception e) {
                log.error("批量模拟中单条失败", e);
                results.add(SimulationResponse.builder()
                        .templateId(request.getTemplateId())
                        .templateVersionId(version.getId())
                        .errors(List.of(SimulationError.builder()
                                .severity("ERROR")
                                .errorCode("SIMULATION_FAILED")
                                .message("模拟执行失败: " + e.getMessage())
                                .build()))
                        .warnings(List.of())
                        .nodeResults(List.of())
                        .edgePath(List.of())
                        .reachedEnd(false)
                        .build());
            }
        }

        // 聚合统计
        Map<String, Integer> nodeVisitFreq = new LinkedHashMap<>();
        Map<String, Integer> edgeHitFreq = new LinkedHashMap<>();
        Map<String, Integer> errorFreq = new LinkedHashMap<>();
        Map<String, Set<String>> routingVariants = new LinkedHashMap<>();

        for (SimulationResponse resp : results) {
            // 节点访问频率
            if (resp.getNodeResults() != null) {
                for (NodeSimulationResult nr : resp.getNodeResults()) {
                    nodeVisitFreq.merge(nr.getNodeId(), 1, Integer::sum);
                }
            }

            // 边命中频率
            if (resp.getEdgePath() != null) {
                for (EdgeMatchDetail ed : resp.getEdgePath()) {
                    if (ed.isMatched()) {
                        String key = ed.getSourceNodeId() + "->" + ed.getTargetNodeId();
                        edgeHitFreq.merge(key, 1, Integer::sum);
                    }
                }
            }

            // 错误频率
            if (resp.getErrors() != null) {
                for (SimulationError err : resp.getErrors()) {
                    errorFreq.merge(err.getErrorCode(), 1, Integer::sum);
                }
            }

            // 路由变体: 每个节点在不同运行中的下一节点
            if (resp.getEdgePath() != null) {
                for (EdgeMatchDetail ed : resp.getEdgePath()) {
                    if (ed.isMatched()) {
                        routingVariants.computeIfAbsent(ed.getSourceNodeId(), k -> new LinkedHashSet<>())
                                .add(ed.getTargetNodeId());
                    }
                }
            }
        }

        int successful = (int) results.stream().filter(r -> r.isReachedEnd() && (r.getErrors() == null || r.getErrors().isEmpty())).count();

        return BatchSimulationResponse.builder()
                .templateId(request.getTemplateId())
                .templateVersionId(version.getId())
                .totalRuns(results.size())
                .successfulRuns(successful)
                .failedRuns(results.size() - successful)
                .results(results)
                .nodeVisitFrequency(nodeVisitFreq)
                .edgeHitFrequency(edgeHitFreq)
                .errorFrequency(errorFreq)
                .routingVariants(routingVariants)
                .build();
    }

    /**
     * 静态错误检测（仅分析图结构，不需要表单数据）
     */
    public List<SimulationError> detectErrors(Long templateVersionId) {
        WfTemplateVersion version = versionMapper.selectById(templateVersionId);
        if (version == null) {
            throw new BusinessException("模板版本不存在: " + templateVersionId);
        }

        ProcessGraph graph = graphBuilder.build(version.getProcessDefinition());
        return detectStaticErrors(graph);
    }

    // ============ 内部方法 ============

    /**
     * 处理单个节点
     */
    private NodeSimulationResult processNode(ProcessGraph.GraphNode node, SimulationRequest request, int order) {
        NodeSimulationResult.NodeSimulationResultBuilder builder = NodeSimulationResult.builder()
                .nodeId(node.getId())
                .nodeName(node.getName())
                .nodeType(node.getType())
                .orderInPath(order);

        // START和END节点不需要解析审批人
        if ("START".equals(node.getType()) || "END".equals(node.getType())) {
            return builder.build();
        }

        // APPROVAL节点
        String approvalType = node.getApprovalType() != null ? node.getApprovalType() : "OR_SIGN";
        builder.approvalType(approvalType);

        // 基础超时配置
        long baseTimeoutHours = node.getTimeoutHours() != null ? node.getTimeoutHours() : DEFAULT_TIMEOUT_HOURS;

        // 解析审批人
        if (node.getApproverType() != null && node.getApproverValue() != null) {
            try {
                List<Long> approverIds = approverResolver.resolve(
                        node.getApproverType(),
                        node.getApproverValue(),
                        request.getSimulatedInitiatorId(),
                        request.getSimulatedInitiatorDeptId(),
                        request.getFormData()
                );
                builder.predictedApproverIds(approverIds);
                builder.approversResolvable(!approverIds.isEmpty());

                if (approverIds.isEmpty()) {
                    builder.approverResolveError("无法解析到审批人");
                    builder.predictedOutcome("SKIP（无审批人，自动跳过）");
                    builder.requiredApprovalCount(0);
                    builder.timeoutHours(0L);
                } else if ("COUNTERSIGN".equals(approvalType)) {
                    // 会签：所有人并行审批，超时取单人超时
                    builder.requiredApprovalCount(approverIds.size());
                    builder.timeoutHours(baseTimeoutHours);
                    builder.predictedOutcome("COUNTERSIGN（需全部 " + approverIds.size() + " 人通过）");
                } else if ("SEQUENTIAL".equals(approvalType)) {
                    // 依次审批：超时 = 单人超时 × 人数
                    builder.requiredApprovalCount(approverIds.size());
                    builder.timeoutHours(baseTimeoutHours * approverIds.size());
                    builder.predictedOutcome("SEQUENTIAL（需 " + approverIds.size() + " 人依次通过）");
                } else {
                    // 或签：任一人通过即可，超时取单人超时
                    builder.requiredApprovalCount(1);
                    builder.timeoutHours(baseTimeoutHours);
                    builder.predictedOutcome("OR_SIGN（" + approverIds.size() + " 人中任意1人通过即可）");
                }
            } catch (Exception e) {
                log.warn("解析审批人失败: node={}, type={}, value={}", node.getId(), node.getApproverType(), node.getApproverValue(), e);
                builder.approversResolvable(false);
                builder.approverResolveError("审批人解析异常: " + e.getMessage());
                builder.predictedOutcome("UNKNOWN（审批人解析失败）");
                builder.requiredApprovalCount(0);
                builder.timeoutHours(baseTimeoutHours);
            }
        } else {
            builder.approversResolvable(false);
            builder.approverResolveError("节点未配置审批人");
            builder.predictedOutcome("SKIP（无审批人配置）");
            builder.requiredApprovalCount(0);
            builder.timeoutHours(0L);
        }

        return builder.build();
    }

    /**
     * 静态图结构错误检测
     */
    private List<SimulationError> detectStaticErrors(ProcessGraph graph) {
        List<SimulationError> errors = new ArrayList<>();

        // 1. 检查START节点
        List<ProcessGraph.GraphNode> startNodes = graph.findNodesByType("START");
        if (startNodes.isEmpty()) {
            errors.add(SimulationError.builder()
                    .severity("ERROR")
                    .errorCode("NO_START_NODE")
                    .message("流程定义中缺少START节点")
                    .build());
        } else if (startNodes.size() > 1) {
            errors.add(SimulationError.builder()
                    .severity("WARNING")
                    .errorCode("MULTIPLE_START_NODES")
                    .message("流程定义中有多个START节点")
                    .build());
        }

        // 2. 检查END节点
        List<ProcessGraph.GraphNode> endNodes = graph.findNodesByType("END");
        if (endNodes.isEmpty()) {
            errors.add(SimulationError.builder()
                    .severity("ERROR")
                    .errorCode("NO_END_NODE")
                    .message("流程定义中缺少END节点")
                    .build());
        }

        // 3. 检查死路: 非END节点无出边
        for (ProcessGraph.GraphNode node : graph.getAllNodes()) {
            if (!"END".equals(node.getType()) && graph.getOutgoingEdges(node.getId()).isEmpty()) {
                errors.add(SimulationError.builder()
                        .severity("ERROR")
                        .errorCode("DEAD_END")
                        .nodeId(node.getId())
                        .message("非END节点无出边: " + node.getName())
                        .build());
            }
        }

        // 4. 悬挂边: source/target指向不存在的节点
        for (ProcessGraph.GraphEdge edge : graph.getAllEdges()) {
            if (graph.getNode(edge.getSource()) == null) {
                errors.add(SimulationError.builder()
                        .severity("ERROR")
                        .errorCode("DANGLING_EDGE")
                        .nodeId(edge.getSource())
                        .message("边的源节点不存在: " + edge.getSource() + " -> " + edge.getTarget())
                        .build());
            }
            if (graph.getNode(edge.getTarget()) == null) {
                errors.add(SimulationError.builder()
                        .severity("ERROR")
                        .errorCode("DANGLING_EDGE")
                        .nodeId(edge.getTarget())
                        .message("边的目标节点不存在: " + edge.getSource() + " -> " + edge.getTarget())
                        .build());
            }
        }

        // 5. BFS不可达检测
        if (!startNodes.isEmpty()) {
            Set<String> reachable = bfs(graph, startNodes.get(0).getId());
            for (String nodeId : graph.getAllNodeIds()) {
                if (!reachable.contains(nodeId)) {
                    ProcessGraph.GraphNode node = graph.getNode(nodeId);
                    errors.add(SimulationError.builder()
                            .severity("WARNING")
                            .errorCode("UNREACHABLE_NODE")
                            .nodeId(nodeId)
                            .message("不可达节点: " + node.getName())
                            .build());
                }
            }
        }

        // 6. 循环检测（DFS着色法）
        List<List<String>> cycles = detectCycles(graph);
        for (List<String> cycle : cycles) {
            errors.add(SimulationError.builder()
                    .severity("ERROR")
                    .errorCode("CYCLE_DETECTED")
                    .nodeId(cycle.get(0))
                    .message("检测到循环: " + String.join(" -> ", cycle))
                    .build());
        }

        return errors;
    }

    /**
     * BFS遍历，返回可达节点集合
     */
    private Set<String> bfs(ProcessGraph graph, String startNodeId) {
        Set<String> visited = new HashSet<>();
        Queue<String> queue = new LinkedList<>();
        queue.add(startNodeId);
        visited.add(startNodeId);

        while (!queue.isEmpty()) {
            String current = queue.poll();
            for (ProcessGraph.GraphEdge edge : graph.getOutgoingEdges(current)) {
                if (!visited.contains(edge.getTarget()) && graph.getNode(edge.getTarget()) != null) {
                    visited.add(edge.getTarget());
                    queue.add(edge.getTarget());
                }
            }
        }

        return visited;
    }

    /**
     * DFS着色法检测循环
     * WHITE=0（未访问）, GRAY=1（正在访问中）, BLACK=2（已完成）
     */
    private List<List<String>> detectCycles(ProcessGraph graph) {
        Map<String, Integer> color = new HashMap<>();
        Map<String, String> parent = new HashMap<>();
        List<List<String>> cycles = new ArrayList<>();

        for (String nodeId : graph.getAllNodeIds()) {
            color.put(nodeId, 0); // WHITE
        }

        for (String nodeId : graph.getAllNodeIds()) {
            if (color.get(nodeId) == 0) {
                dfsVisit(graph, nodeId, color, parent, cycles);
            }
        }

        return cycles;
    }

    private void dfsVisit(ProcessGraph graph, String nodeId,
                          Map<String, Integer> color, Map<String, String> parent,
                          List<List<String>> cycles) {
        color.put(nodeId, 1); // GRAY

        for (ProcessGraph.GraphEdge edge : graph.getOutgoingEdges(nodeId)) {
            String next = edge.getTarget();
            if (!color.containsKey(next)) continue; // 目标节点不存在，跳过

            if (color.get(next) == 1) {
                // 回边 → 发现循环，重建循环路径
                List<String> cycle = new ArrayList<>();
                cycle.add(next);
                String curr = nodeId;
                while (!curr.equals(next)) {
                    cycle.add(curr);
                    curr = parent.getOrDefault(curr, next);
                    // 防止死循环
                    if (curr.equals(next)) break;
                }
                cycle.add(next);
                Collections.reverse(cycle);
                cycles.add(cycle);
            } else if (color.get(next) == 0) {
                parent.put(next, nodeId);
                dfsVisit(graph, next, color, parent, cycles);
            }
        }

        color.put(nodeId, 2); // BLACK
    }

    /**
     * 解析模板版本
     */
    WfTemplateVersion resolveVersion(Long templateId, Long templateVersionId) {
        if (templateVersionId != null) {
            WfTemplateVersion version = versionMapper.selectById(templateVersionId);
            if (version == null) {
                throw new BusinessException("模板版本不存在: " + templateVersionId);
            }
            return version;
        }

        WfTemplate template = templateMapper.selectById(templateId);
        if (template == null) {
            throw new BusinessException("模板不存在: " + templateId);
        }

        WfTemplateVersion version = versionMapper.selectOne(
                new LambdaQueryWrapper<WfTemplateVersion>()
                        .eq(WfTemplateVersion::getTemplateId, templateId)
                        .eq(WfTemplateVersion::getVersion, template.getCurrentVersion())
                        .eq(WfTemplateVersion::getStatus, "PUBLISHED")
        );

        if (version == null) {
            throw new BusinessException("模板无已发布的版本，请先发布模板");
        }

        return version;
    }

    private SimulationResponse buildErrorResponse(SimulationRequest request, WfTemplateVersion version,
                                                   WfTemplate template, List<SimulationError> errors,
                                                   List<SimulationError> warnings, long startTime) {
        return SimulationResponse.builder()
                .templateId(request.getTemplateId())
                .templateVersionId(version.getId())
                .versionNumber(version.getVersion())
                .nodeResults(List.of())
                .edgePath(List.of())
                .errors(errors)
                .warnings(warnings)
                .reachedEnd(false)
                .totalNodesVisited(0)
                .simulationTimeMs(System.currentTimeMillis() - startTime)
                .build();
    }

    /**
     * 保存模拟审计日志
     */
    private void saveSimulationAuditLog(SimulationRequest request, WfTemplateVersion version,
                                         WfTemplate template, List<NodeSimulationResult> nodeResults,
                                         List<SimulationError> errors, long startTime) {
        try {
            WfAuditLog auditLog = new WfAuditLog();
            auditLog.setInstanceId(null); // 模拟不关联真实实例
            auditLog.setTemplateId(template.getId());
            auditLog.setTemplateVersionId(version.getId());
            auditLog.setOperatorId(request.getSimulatedInitiatorId());
            auditLog.setOperationType("SIMULATION_RUN");
            auditLog.setOperationDesc("流程模拟: " + template.getTemplateName());

            String requestJson = objectMapper.writeValueAsString(request);
            auditLog.setRequestParams(requestJson);

            Map<String, Object> summary = new HashMap<>();
            summary.put("nodesVisited", nodeResults.size());
            summary.put("errorCount", errors.size());
            summary.put("simulationTimeMs", System.currentTimeMillis() - startTime);
            auditLog.setResponseResult(objectMapper.writeValueAsString(summary));

            auditLog.setCostTime(System.currentTimeMillis() - startTime);
            auditLogMapper.insert(auditLog);
        } catch (Exception e) {
            log.warn("保存模拟审计日志失败", e);
        }
    }
}
