package com.example.workflow.dto.simulation;

import lombok.Builder;
import lombok.Data;

/**
 * 边命中详情
 */
@Data
@Builder
public class EdgeMatchDetail {

    /** 源节点ID */
    private String sourceNodeId;

    /** 目标节点ID */
    private String targetNodeId;

    /** 优先级 */
    private Integer priority;

    /** 条件JSON */
    private String conditionJson;

    /** 是否命中 */
    private boolean matched;

    /** 匹配原因说明 */
    private String matchReason;
}
