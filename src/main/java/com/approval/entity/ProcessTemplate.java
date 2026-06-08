package com.approval.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("wf_process_template")
public class ProcessTemplate {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String templateKey;
    private String name;
    private String category;
    private String description;
    private String status;
    private Integer currentVersion;
    private Long createdBy;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
