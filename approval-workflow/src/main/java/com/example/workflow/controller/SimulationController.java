package com.example.workflow.controller;

import com.example.workflow.dto.request.BatchSimulateRequest;
import com.example.workflow.dto.request.SimulateProcessRequest;
import com.example.workflow.dto.request.VersionDiffRequest;
import com.example.workflow.dto.response.*;
import com.example.workflow.service.impl.ProcessSimulationServiceImpl;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 流程模拟与影响分析接口
 */
@RestController
@RequestMapping("/api/simulation")
@RequiredArgsConstructor
public class SimulationController {

    private final ProcessSimulationServiceImpl simulationService;

    /**
     * 单次流程模拟
     */
    @PostMapping("/simulate")
    public ApiResult<SimulationResult> simulate(
            @Valid @RequestBody SimulateProcessRequest request) {
        return ApiResult.success(simulationService.simulate(request));
    }

    /**
     * 批量流程模拟
     */
    @PostMapping("/simulate/batch")
    public ApiResult<BatchSimulationResult> batchSimulate(
            @Valid @RequestBody BatchSimulateRequest request) {
        return ApiResult.success(simulationService.batchSimulate(request));
    }

    /**
     * 版本对比
     */
    @PostMapping("/diff")
    public ApiResult<VersionDiffResult> diffVersions(
            @Valid @RequestBody VersionDiffRequest request) {
        return ApiResult.success(simulationService.diffVersions(request));
    }

    /**
     * 流程定义验证（仅做错误检测，不做模拟）
     */
    @PostMapping("/validate")
    public ApiResult<ProcessValidationResult> validateProcess(
            @Valid @RequestBody SimulateProcessRequest request) {
        return ApiResult.success(simulationService.validateOnly(request));
    }
}
