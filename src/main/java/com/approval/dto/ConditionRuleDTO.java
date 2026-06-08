package com.approval.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ConditionRuleDTO {
    private String ruleName;
    @NotBlank(message = "判断字段不能为空")
    private String fieldKey;
    @NotBlank(message = "运算符不能为空")
    private String operator;
    @NotBlank(message = "比较值不能为空")
    private String value;
    @NotBlank(message = "目标节点不能为空")
    private String targetNodeKey;
    private Integer priority = 0;
}
