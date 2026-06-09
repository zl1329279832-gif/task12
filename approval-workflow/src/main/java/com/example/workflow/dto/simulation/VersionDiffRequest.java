package com.example.workflow.dto.simulation;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 版本差异对比请求
 */
@Data
public class VersionDiffRequest {

    /** 模板ID */
    @NotNull(message = "模板ID不能为空")
    private Long templateId;

    /** 版本A的ID */
    @NotNull(message = "版本A ID不能为空")
    private Long versionIdA;

    /** 版本B的ID */
    @NotNull(message = "版本B ID不能为空")
    private Long versionIdB;

    /** 可选：用于行为对比的测试表单数据集 */
    private List<Map<String, Object>> testFormDataSets;

    /** 模拟发起人ID */
    private Long simulatedInitiatorId;

    /** 模拟发起人部门ID */
    private Long simulatedInitiatorDeptId;
}
