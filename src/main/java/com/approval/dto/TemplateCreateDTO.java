package com.approval.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class TemplateCreateDTO {
    @NotBlank(message = "模板标识不能为空")
    private String templateKey;
    @NotBlank(message = "模板名称不能为空")
    private String name;
    private String category;
    private String description;
}
