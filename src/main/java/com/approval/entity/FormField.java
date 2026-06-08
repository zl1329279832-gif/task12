package com.approval.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("wf_form_field")
public class FormField {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long templateId;
    private String fieldKey;
    private String fieldName;
    private String fieldType;
    @TableField("required")
    private Integer required;
    private String options;
    private String defaultValue;
    private Integer sortOrder;
    private String placeholder;
    private String validationRule;
    private LocalDateTime createdAt;
    @TableLogic
    private Integer deleted;
}
