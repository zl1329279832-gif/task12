package com.approval.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("wf_attachment")
public class Attachment {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long instanceId;
    private String fieldKey;
    private String fileName;
    private String filePath;
    private Long fileSize;
    private String contentType;
    private Long uploadedBy;
    private LocalDateTime createdAt;
    @TableLogic
    private Integer deleted;
}
