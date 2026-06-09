package com.example.workflow.dto.response;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 批量流程模拟结果
 */
@Data
public class BatchSimulationResult {

    /** 各组模拟结果 */
    private List<SingleRunResult> results;

    /** 批量模拟总耗时（毫秒） */
    private long totalCostTimeMs;

    @Data
    public static class SingleRunResult {
        /** 数据组序号（从0开始） */
        private int index;
        /** 该组使用的表单数据 */
        private Map<String, Object> formData;
        /** 该组模拟结果 */
        private SimulationResult simulationResult;
        /** 错误信息（如果该组模拟失败） */
        private String errorMessage;
    }
}
