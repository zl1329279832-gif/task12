package com.example.workflow.dto.simulation;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 单条模拟响应
 */
@Data
@Builder
public class SimulationResponse {

    private Long templateId;
    private Long templateVersionId;
    private Integer versionNumber;

    /** 每个节点的模拟结果 */
    private List<NodeSimulationResult> nodeResults;

    /** 命中的边路径（按遍历顺序） */
    private List<EdgeMatchDetail> edgePath;

    /** 错误列表 */
    private List<SimulationError> errors;

    /** 警告列表 */
    private List<SimulationError> warnings;

    /** 是否到达结束节点 */
    private boolean reachedEnd;

    /** 访问的节点总数 */
    private int totalNodesVisited;

    /** 模拟耗时（毫秒） */
    private long simulationTimeMs;
}
