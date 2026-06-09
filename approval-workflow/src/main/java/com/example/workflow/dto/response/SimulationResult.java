package com.example.workflow.dto.response;

import lombok.Data;

import java.util.List;

/**
 * 流程模拟总结果
 */
@Data
public class SimulationResult {

    /** 模拟路径：按执行顺序排列的节点结果列表 */
    private List<SimulationNodeResult> path;

    /** 流程验证结果（错误检测） */
    private ProcessValidationResult validation;

    /** 是否成功到达END节点 */
    private boolean reachedEnd;

    /** 是否检测到循环路径 */
    private boolean circularPathDetected;

    /** 模拟总节点数 */
    private int totalNodesTraversed;

    /** 模拟耗时（毫秒） */
    private long costTimeMs;
}
