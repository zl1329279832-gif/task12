package com.example.workflow.dto.response;

import lombok.Data;

import java.util.List;

/**
 * 单节点模拟结果
 */
@Data
public class SimulationNodeResult {

    /** 节点ID */
    private String nodeId;

    /** 节点名称 */
    private String nodeName;

    /** 节点类型：START / APPROVAL / END */
    private String nodeType;

    /** 审批类型：OR_SIGN / COUNTERSIGN / SEQUENTIAL（仅APPROVAL节点） */
    private String approvalType;

    /** 解析出的审批人ID列表 */
    private List<Long> resolvedApproverIds;

    /** 审批人配置原始信息 */
    private ApproverConfig approverConfig;

    /** 审批人是否为空（触发自动跳过） */
    private boolean autoSkipped;

    /** 进入此节点所经过的边信息 */
    private EdgeInfo incomingEdge;

    /** 超时截止时间（模拟值） */
    private String timeoutTime;

    /** 可能的审批结果说明 */
    private ApprovalOutcome possibleOutcome;

    @Data
    public static class ApproverConfig {
        private String type;
        private String value;
    }

    @Data
    public static class EdgeInfo {
        private String sourceNodeId;
        private String targetNodeId;
        private String conditionJson;
        private boolean conditionMatched;
        private Integer priority;
    }

    @Data
    public static class ApprovalOutcome {
        /** 或签说明 */
        private String orSignDesc;
        /** 会签说明 */
        private String countersignDesc;
        /** 依次审批说明 */
        private String sequentialDesc;
    }
}
