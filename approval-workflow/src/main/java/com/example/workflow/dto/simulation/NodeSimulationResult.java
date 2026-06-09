package com.example.workflow.dto.simulation;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 单个节点的模拟结果
 */
@Data
@Builder
public class NodeSimulationResult {

    /** 节点ID */
    private String nodeId;

    /** 节点名称 */
    private String nodeName;

    /** 节点类型: START, APPROVAL, END */
    private String nodeType;

    /** 审批类型: OR_SIGN, COUNTERSIGN, SEQUENTIAL */
    private String approvalType;

    /** 预测的审批人ID列表 */
    private List<Long> predictedApproverIds;

    /** 审批人是否可解析 */
    private boolean approversResolvable;

    /** 审批人解析错误信息 */
    private String approverResolveError;

    /** 预测结果描述 */
    private String predictedOutcome;

    /** 需要的审批票数 */
    private Integer requiredApprovalCount;

    /** 超时时间（小时） */
    private Long timeoutHours;

    /** 在路径中的顺序 */
    private int orderInPath;
}
