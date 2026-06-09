package com.example.workflow.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 批量流程模拟请求
 */
@Data
public class BatchSimulateRequest {

    /** 模板版本ID */
    @NotNull(message = "模板版本ID不能为空")
    private Long templateVersionId;

    /** 发起人ID */
    @NotNull(message = "发起人ID不能为空")
    private Long initiatorId;

    /** 发起人部门ID */
    private Long initiatorDeptId;

    /** 多组模拟表单数据，每组对应一次模拟 */
    @NotEmpty(message = "至少需要一组表单数据")
    @Size(max = 20, message = "单次批量模拟不超过20组")
    private List<Map<String, Object>> formDataList;

    /** 操作人ID（用于审计日志） */
    @NotNull(message = "操作人ID不能为空")
    private Long operatorId;
}
