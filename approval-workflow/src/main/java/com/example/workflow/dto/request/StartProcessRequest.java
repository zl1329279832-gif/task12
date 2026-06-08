package com.example.workflow.dto.request;

import com.example.workflow.domain.entity.WfFormData;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 发起流程请求
 */
@Data
public class StartProcessRequest {

    @NotBlank(message = "模板编码不能为空")
    private String templateCode;

    @NotBlank(message = "标题不能为空")
    private String title;

    @NotNull(message = "发起人ID不能为空")
    private Long initiatorId;

    private Long initiatorDeptId;

    /** 表单数据 */
    private List<WfFormData> formDataList;
}
