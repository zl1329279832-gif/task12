package com.example.workflow.dto.simulation;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.Map;

/**
 * 单条流程模拟请求
 */
@Data
public class SimulationRequest {

    /** 模板ID */
    @NotNull(message = "模板ID不能为空")
    private Long templateId;

    /** 模板版本ID，为空则使用当前发布版本 */
    private Long templateVersionId;

    /** 模拟表单数据 */
    @NotNull(message = "表单数据不能为空")
    private Map<String, Object> formData;

    /** 模拟发起人ID */
    private Long simulatedInitiatorId;

    /** 模拟发起人部门ID */
    private Long simulatedInitiatorDeptId;
}
