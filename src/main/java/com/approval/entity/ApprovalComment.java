package com.approval.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("wf_approval_comment")
public class ApprovalComment {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long instanceId;
    private Long taskId;
    private String nodeKey;
    @TableField("action_type")
    private String action;
    private String remark;
    private Long operatorId;
    private String operatorName;
    private LocalDateTime createdAt;
}
