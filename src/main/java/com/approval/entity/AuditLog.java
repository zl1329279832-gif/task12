package com.approval.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("wf_audit_log")
public class AuditLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long instanceId;
    private Long templateId;
    @TableField("action_type")
    private String action;
    private String detail;
    private Long operatorId;
    private String operatorName;
    private String ipAddress;
    private LocalDateTime createdAt;
}
