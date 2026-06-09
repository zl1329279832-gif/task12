package com.example.workflow.dto.simulation;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 批量模拟响应
 */
@Data
@Builder
public class BatchSimulationResponse {

    private Long templateId;
    private Long templateVersionId;

    /** 总运行数 */
    private int totalRuns;

    /** 成功数（到达结束节点且无错误） */
    private int successfulRuns;

    /** 失败数 */
    private int failedRuns;

    /** 每条模拟结果 */
    private List<SimulationResponse> results;

    /** 节点访问频率: nodeId -> 访问次数 */
    private Map<String, Integer> nodeVisitFrequency;

    /** 边命中频率: "source->target" -> 命中次数 */
    private Map<String, Integer> edgeHitFrequency;

    /** 错误频率: errorCode -> 出现次数 */
    private Map<String, Integer> errorFrequency;

    /** 路由变体: nodeId -> 该节点在不同运行中指向的不同下一节点集合 */
    private Map<String, Set<String>> routingVariants;
}
