package com.example.workflow.service.simulation;

import lombok.Builder;
import lombok.Data;

import java.util.*;

/**
 * 流程定义的内存图结构
 */
@Data
@Builder
public class ProcessGraph {

    /** 节点映射: nodeId -> GraphNode */
    @Builder.Default
    private Map<String, GraphNode> nodeMap = new LinkedHashMap<>();

    /** 邻接表: sourceNodeId -> 出边列表 */
    @Builder.Default
    private Map<String, List<GraphEdge>> adjacency = new HashMap<>();

    /** 所有边 */
    @Builder.Default
    private List<GraphEdge> allEdges = new ArrayList<>();

    /**
     * 获取指定节点的出边
     */
    public List<GraphEdge> getOutgoingEdges(String nodeId) {
        return adjacency.getOrDefault(nodeId, Collections.emptyList());
    }

    /**
     * 获取指定节点
     */
    public GraphNode getNode(String nodeId) {
        return nodeMap.get(nodeId);
    }

    /**
     * 获取所有节点ID
     */
    public Set<String> getAllNodeIds() {
        return nodeMap.keySet();
    }

    /**
     * 获取所有节点
     */
    public Collection<GraphNode> getAllNodes() {
        return nodeMap.values();
    }

    /**
     * 按类型查找节点
     */
    public Optional<GraphNode> findNodeByType(String type) {
        return nodeMap.values().stream()
                .filter(n -> type.equals(n.getType()))
                .findFirst();
    }

    /**
     * 按类型查找所有节点
     */
    public List<GraphNode> findNodesByType(String type) {
        return nodeMap.values().stream()
                .filter(n -> type.equals(n.getType()))
                .toList();
    }

    // ============ 内部数据结构 ============

    @Data
    @Builder
    public static class GraphNode {
        private String id;
        private String name;
        private String type;           // START, APPROVAL, END
        private String approvalType;    // OR_SIGN, COUNTERSIGN, SEQUENTIAL
        private String approverType;    // ROLE, DEPT_HEAD, SUPERIOR, SPECIFIED, FORM_FIELD
        private String approverValue;
        private Long timeoutHours;
        /** 完整的节点属性（用于diff比较） */
        @Builder.Default
        private Map<String, Object> properties = new HashMap<>();
    }

    @Data
    @Builder
    public static class GraphEdge {
        private String source;
        private String target;
        private String condition;       // 条件JSON，null表示无条件
        @Builder.Default
        private int priority = 999;

        /** 边的唯一标识: source->target */
        public String getKey() {
            return source + "->" + target;
        }
    }
}
