package com.example.workflow.dto.simulation;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 批量流程模拟请求
 */
@Data
public class BatchSimulationRequest {

    /** 模板ID */
    @NotNull(message = "模板ID不能为空")
    private Long templateId;

    /** 模板版本ID，为空则使用当前发布版本 */
    private Long templateVersionId;

    /** 多组模拟表单数据 */
    @NotEmpty(message = "表单数据集不能为空")
    private List<Map<String, Object>> formDataSets;

    /** 模拟发起人ID */
    private Long simulatedInitiatorId;

    /** 模拟发起人部门ID */
    private Long simulatedInitiatorDeptId;
}
