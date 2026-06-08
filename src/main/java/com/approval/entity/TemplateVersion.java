package com.approval.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("wf_template_version")
public class TemplateVersion {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long templateId;
    private Integer version;
    private String formSchema;
    private String nodeSchema;
    private LocalDateTime publishedAt;
    private Long publishedBy;
    private LocalDateTime createdAt;
}
