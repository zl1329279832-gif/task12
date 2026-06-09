package com.example.workflow.dto.response;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 版本差异报告
 */
@Data
public class VersionDiffResult {

    private Long sourceVersionId;
    private Integer sourceVersion;
    private Long targetVersionId;
    private Integer targetVersion;

    /** 新增的节点 */
    private List<NodeChange> addedNodes = new ArrayList<>();
    /** 删除的节点 */
    private List<NodeChange> removedNodes = new ArrayList<>();
    /** 修改的节点 */
    private List<NodeModification> modifiedNodes = new ArrayList<>();

    /** 新增的边 */
    private List<EdgeChange> addedEdges = new ArrayList<>();
    /** 删除的边 */
    private List<EdgeChange> removedEdges = new ArrayList<>();
    /** 修改的边 */
    private List<EdgeModification> modifiedEdges = new ArrayList<>();

    /** 变更摘要 */
    private String summary;

    @Data
    public static class NodeChange {
        private String nodeId;
        private String nodeName;
        private String nodeType;
        private String approvalType;
        private String approverType;
        private String approverValue;
    }

    @Data
    public static class NodeModification {
        private String nodeId;
        private String field;
        private String oldValue;
        private String newValue;
    }

    @Data
    public static class EdgeChange {
        private String source;
        private String target;
        private String condition;
        private Integer priority;
    }

    @Data
    public static class EdgeModification {
        private String source;
        private String target;
        private String field;
        private String oldValue;
        private String newValue;
    }
}
