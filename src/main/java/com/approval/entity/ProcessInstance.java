package com.approval.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("wf_process_instance")
public class ProcessInstance {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String instanceNo;
    private Long templateId;
    private Long templateVersionId;
    private String title;
    private String status;
    private String currentNodeKey;
    private Long initiatorId;
    private String initiatorName;
    private Long deptId;
    private String formData;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
    @TableLogic
    private Integer deleted;
}
