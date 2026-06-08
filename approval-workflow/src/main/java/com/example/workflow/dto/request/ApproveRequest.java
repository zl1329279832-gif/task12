package com.example.workflow.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 审批操作请求
 */
@Data
public class ApproveRequest {

    @NotNull(message = "任务ID不能为空")
    private Long taskId;

    @NotNull(message = "审批人ID不能为空")
    private Long approverId;

    @NotBlank(message = "操作类型不能为空")
    private String actionType; // APPROVE / REJECT / DELEGATE / WITHDRAW

    private String comment;

    /** 转交目标人ID */
    private Long delegateToUserId;

    /** 驳回到指定节点ID */
    private String targetNodeId;
}
