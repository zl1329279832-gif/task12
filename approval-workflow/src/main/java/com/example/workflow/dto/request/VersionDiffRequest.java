package com.example.workflow.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 版本对比请求
 */
@Data
public class VersionDiffRequest {

    /** 源版本ID（旧版本） */
    @NotNull(message = "源版本ID不能为空")
    private Long sourceVersionId;

    /** 目标版本ID（新版本） */
    @NotNull(message = "目标版本ID不能为空")
    private Long targetVersionId;

    /** 操作人ID（用于审计日志） */
    @NotNull(message = "操作人ID不能为空")
    private Long operatorId;
}
