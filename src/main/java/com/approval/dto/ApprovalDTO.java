package com.approval.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class ApprovalDTO {
    @NotNull(message = "任务ID不能为空")
    private Long taskId;
    @NotNull(message = "操作人ID不能为空")
    private Long operatorId;
    private String operatorName;
    private String comment;
    private String targetNodeKey;
    private Long transferToUserId;
    private String transferToUserName;
}
