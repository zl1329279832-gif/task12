package com.example.workflow.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 保存模板请求
 */
@Data
public class SaveTemplateRequest {

    private Long templateId;

    @NotBlank(message = "模板编码不能为空")
    private String templateCode;

    @NotBlank(message = "模板名称不能为空")
    private String templateName;

    private String description;
    private String categoryCode;

    /** 表单配置JSON */
    private String formConfig;

    /** 流程定义JSON */
    @NotBlank(message = "流程定义不能为空")
    private String processDefinition;

    private String changeLog;
}
