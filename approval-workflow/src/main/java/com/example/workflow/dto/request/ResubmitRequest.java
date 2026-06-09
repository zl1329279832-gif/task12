package com.example.workflow.dto.request;

import com.example.workflow.domain.entity.WfFormData;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 撤回重提请求
 */
@Data
public class ResubmitRequest {

    @NotNull(message = "流程实例ID不能为空")
    private Long instanceId;

    @NotNull(message = "发起人ID不能为空")
    private Long initiatorId;

    /** 新标题（可选） */
    private String title;

    /** 更新的表单数据（可选） */
    private List<WfFormData> formDataList;
}
