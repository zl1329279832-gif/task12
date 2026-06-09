package com.example.workflow.dto.response;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 流程定义验证结果（错误检测）
 */
@Data
public class ProcessValidationResult {

    /** 条件中引用但表单数据中缺失的字段 */
    private List<MissingFieldWarning> missingFields = new ArrayList<>();

    /** 不可达节点（从START无法到达） */
    private List<UnreachableNodeWarning> unreachableNodes = new ArrayList<>();

    /** 可能永远不成立的条件 */
    private List<DeadConditionWarning> deadConditions = new ArrayList<>();

    /** 是否存在问题 */
    private boolean hasWarnings;

    @Data
    public static class MissingFieldWarning {
        private String fieldCode;
        private String referencedInEdge;
        private String conditionJson;
    }

    @Data
    public static class UnreachableNodeWarning {
        private String nodeId;
        private String nodeName;
        private String nodeType;
    }

    @Data
    public static class DeadConditionWarning {
        private String edgeSource;
        private String edgeTarget;
        private String conditionJson;
        private String reason;
    }
}
