package com.example.workflow.service.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * 流程定义JSON解析器
 * 将processDefinition JSON解析为ProcessGraph内存图结构
 */
@Slf4j
@Component
public class GraphBuilder {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 从JSON字符串构建ProcessGraph
     */
    public ProcessGraph build(String processDefinitionJson) {
        try {
            JsonNode definition = objectMapper.readTree(processDefinitionJson);
            return build(definition);
        } catch (Exception e) {
            log.error("解析流程定义JSON失败", e);
            throw new RuntimeException("流程定义格式错误: " + e.getMessage(), e);
        }
    }

    /**
     * 从JsonNode构建ProcessGraph
     */
    public ProcessGraph build(JsonNode definition) {
        Map<String, ProcessGraph.GraphNode> nodeMap = new LinkedHashMap<>();
        Map<String, List<ProcessGraph.GraphEdge>> adjacency = new HashMap<>();
        List<ProcessGraph.GraphEdge> allEdges = new ArrayList<>();

        // 解析节点
        JsonNode nodesNode = definition.get("nodes");
        if (nodesNode != null && nodesNode.isArray()) {
            for (JsonNode n : nodesNode) {
                ProcessGraph.GraphNode node = parseNode(n);
                nodeMap.put(node.getId(), node);
            }
        }

        // 解析边
        JsonNode edgesNode = definition.get("edges");
        if (edgesNode != null && edgesNode.isArray()) {
            for (JsonNode e : edgesNode) {
                ProcessGraph.GraphEdge edge = parseEdge(e);
                allEdges.add(edge);
                adjacency.computeIfAbsent(edge.getSource(), k -> new ArrayList<>()).add(edge);
            }
        }

        return ProcessGraph.builder()
                .nodeMap(nodeMap)
                .adjacency(adjacency)
                .allEdges(allEdges)
                .build();
    }

    private ProcessGraph.GraphNode parseNode(JsonNode n) {
        Map<String, Object> properties = new HashMap<>();
        n.fieldNames().forEachRemaining(field -> properties.put(field, getJsonValue(n.get(field))));

        ProcessGraph.GraphNode.GraphNodeBuilder builder = ProcessGraph.GraphNode.builder()
                .id(n.get("id").asText())
                .name(n.has("name") ? n.get("name").asText() : "")
                .type(n.get("type").asText())
                .properties(properties);

        // 审批节点特有属性
        if (n.has("approvalType")) {
            builder.approvalType(n.get("approvalType").asText());
        }

        // 审批人配置
        if (n.has("approver") && n.get("approver").isObject()) {
            JsonNode approver = n.get("approver");
            if (approver.has("type")) {
                builder.approverType(approver.get("type").asText());
            }
            if (approver.has("value")) {
                builder.approverValue(approver.get("value").asText());
            }
        }

        // 超时配置
        if (n.has("timeoutConfig") && n.get("timeoutConfig").isObject()) {
            JsonNode timeout = n.get("timeoutConfig");
            if (timeout.has("hours")) {
                builder.timeoutHours(timeout.get("hours").asLong());
            }
        }

        return builder.build();
    }

    private ProcessGraph.GraphEdge parseEdge(JsonNode e) {
        String condition = null;
        if (e.has("condition") && !e.get("condition").isNull()) {
            condition = e.get("condition").asText();
        }

        int priority = 999;
        if (e.has("priority")) {
            priority = e.get("priority").asInt();
        }

        return ProcessGraph.GraphEdge.builder()
                .source(e.get("source").asText())
                .target(e.get("target").asText())
                .condition(condition)
                .priority(priority)
                .build();
    }

    /**
     * 将JsonNode转为Java对象（用于properties Map）
     */
    private Object getJsonValue(JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (node.isTextual()) return node.asText();
        if (node.isNumber()) return node.numberValue();
        if (node.isBoolean()) return node.booleanValue();
        if (node.isArray() || node.isObject()) return node.toString();
        return node.asText();
    }
}
