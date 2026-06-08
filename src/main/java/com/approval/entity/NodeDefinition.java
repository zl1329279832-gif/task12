package com.approval.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("wf_node_definition")
public class NodeDefinition {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long templateId;
    private String nodeKey;
    private String nodeName;
    private String nodeType;
    private String approveType;
    private String assigneeType;
    private String assigneeValue;
    private Integer timeoutHours;
    private Integer sortOrder;
    private String nextNodeKey;
    private LocalDateTime createdAt;
    @TableLogic
    private Integer deleted;
}
