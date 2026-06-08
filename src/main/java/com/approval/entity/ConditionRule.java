package com.approval.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("wf_condition_rule")
public class ConditionRule {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long nodeId;
    private Long templateId;
    private String ruleName;
    private String fieldKey;
    private String ruleOperator;
    private String ruleValue;
    private String targetNodeKey;
    private Integer priority;
    private LocalDateTime createdAt;
    @TableLogic
    private Integer deleted;
}
