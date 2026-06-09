package com.example.workflow.dto.simulation;

import lombok.Builder;
import lombok.Data;

import java.util.Map;

/**
 * 模拟错误或警告
 */
@Data
@Builder
public class SimulationError {

    /** 严重程度: ERROR, WARNING */
    private String severity;

    /** 错误码: NO_START_NODE, NO_END_NODE, DEAD_END, UNREACHABLE_NODE, CYCLE_DETECTED, DANGLING_EDGE, NO_MATCHING_EDGE */
    private String errorCode;

    /** 关联的节点ID */
    private String nodeId;

    /** 错误描述 */
    private String message;

    /** 附加上下文 */
    private Map<String, Object> context;
}
