package com.example.workflow.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.Map;

/**
 * 单次流程模拟请求
 */
@Data
public class SimulateProcessRequest {

    /** 模板版本ID */
    @NotNull(message = "模板版本ID不能为空")
    private Long templateVersionId;

    /** 发起人ID */
    @NotNull(message = "发起人ID不能为空")
    private Long initiatorId;

    /** 发起人部门ID */
    private Long initiatorDeptId;

    /** 模拟表单数据 (fieldCode -> fieldValue) */
    @NotNull(message = "表单数据不能为空")
    private Map<String, Object> formData;

    /** 操作人ID（用于审计日志） */
    @NotNull(message = "操作人ID不能为空")
    private Long operatorId;
}
