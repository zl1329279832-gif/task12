package com.approval.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class FormFieldDTO {
    @NotBlank(message = "字段标识不能为空")
    private String fieldKey;
    @NotBlank(message = "字段名称不能为空")
    private String fieldName;
    @NotBlank(message = "字段类型不能为空")
    private String fieldType;
    private Integer required = 0;
    private String options;
    private String defaultValue;
    private Integer sortOrder = 0;
    private String placeholder;
    private String validationRule;
}
