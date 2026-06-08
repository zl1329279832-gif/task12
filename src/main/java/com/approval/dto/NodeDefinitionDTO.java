package com.approval.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;

@Data
public class NodeDefinitionDTO {
    @NotBlank(message = "节点标识不能为空")
    private String nodeKey;
    @NotBlank(message = "节点名称不能为空")
    private String nodeName;
    @NotBlank(message = "节点类型不能为空")
    private String nodeType;
    private String approveType;
    private String assigneeType;
    private String assigneeValue;
    private Integer timeoutHours;
    private Integer sortOrder = 0;
    private String nextNodeKey;
    private List<ConditionRuleDTO> conditions;
}
