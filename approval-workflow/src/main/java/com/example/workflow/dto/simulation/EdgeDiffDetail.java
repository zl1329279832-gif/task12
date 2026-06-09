package com.example.workflow.dto.simulation;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 边差异详情
 */
@Data
@Builder
public class EdgeDiffDetail {

    /** 源节点ID */
    private String sourceNodeId;

    /** 目标节点ID */
    private String targetNodeId;

    /** 变更类型: ADDED, REMOVED, MODIFIED */
    private String changeType;

    /** 版本A的条件 */
    private String conditionA;

    /** 版本B的条件 */
    private String conditionB;

    /** 版本A的优先级 */
    private Integer priorityA;

    /** 版本B的优先级 */
    private Integer priorityB;

    /** 变更的属性列表 */
    private List<String> changedProperties;
}
