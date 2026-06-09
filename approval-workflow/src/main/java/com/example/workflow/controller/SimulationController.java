package com.example.workflow.controller;

import com.example.workflow.dto.response.ApiResult;
import com.example.workflow.dto.simulation.*;
import com.example.workflow.service.simulation.ProcessImpactAnalysisService;
import com.example.workflow.service.simulation.ProcessSimulationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 流程模拟与影响分析接口
 */
@RestController
@RequestMapping("/api/simulation")
@RequiredArgsConstructor
public class SimulationController {

    private final ProcessSimulationService simulationService;
    private final ProcessImpactAnalysisService impactAnalysisService;

    /**
     * 单条流程模拟
     * 输入模拟表单数据，返回每个节点的预计审批人、条件命中路径、超时升级时间等
     */
    @PostMapping("/run")
    public ApiResult<SimulationResponse> simulate(@Valid @RequestBody SimulationRequest request) {
        return ApiResult.success(simulationService.simulate(request));
    }

    /**
     * 批量流程模拟
     * 输入多组模拟表单数据，返回每条结果及聚合统计
     */
    @PostMapping("/batch")
    public ApiResult<BatchSimulationResponse> batchSimulate(@Valid @RequestBody BatchSimulationRequest request) {
        return ApiResult.success(simulationService.batchSimulate(request));
    }

    /**
     * 静态错误检测
     * 分析模板版本的结构错误（死路、不可达节点、循环等），无需表单数据
     */
    @GetMapping("/errors/{templateVersionId}")
    public ApiResult<List<SimulationError>> detectErrors(@PathVariable Long templateVersionId) {
        return ApiResult.success(simulationService.detectErrors(templateVersionId));
    }

    /**
     * 版本差异分析
     * 比较两个模板版本的结构差异和行为差异
     */
    @PostMapping("/diff")
    public ApiResult<VersionDiffResponse> diffVersions(@Valid @RequestBody VersionDiffRequest request) {
        return ApiResult.success(impactAnalysisService.diffVersions(request));
    }
}
