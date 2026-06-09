package com.example.workflow.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.workflow.domain.entity.WfInstance;
import com.example.workflow.domain.entity.WfTask;
import com.example.workflow.dto.request.ApproveRequest;
import com.example.workflow.dto.request.ResubmitRequest;
import com.example.workflow.dto.request.StartProcessRequest;
import com.example.workflow.dto.response.ApiResult;
import com.example.workflow.dto.response.InstanceDetail;
import com.example.workflow.service.impl.WorkflowEngineServiceImpl;
import com.example.workflow.service.impl.WorkflowQueryServiceImpl;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 工作流接口
 */
@RestController
@RequestMapping("/api/workflow")
@RequiredArgsConstructor
public class WorkflowController {

    private final WorkflowEngineServiceImpl workflowEngine;
    private final WorkflowQueryServiceImpl workflowQuery;

    /**
     * 发起流程
     */
    @PostMapping("/start")
    public ApiResult<Long> startProcess(@Valid @RequestBody StartProcessRequest request) {
        Long instanceId = workflowEngine.startProcess(request);
        return ApiResult.success(instanceId);
    }

    /**
     * 审批操作（通过/驳回/转交/撤回/加签）
     */
    @PostMapping("/approve")
    public ApiResult<Void> approve(@Valid @RequestBody ApproveRequest request) {
        workflowEngine.approve(request);
        return ApiResult.success();
    }

    /**
     * 撤回后重新提交
     */
    @PostMapping("/resubmit")
    public ApiResult<Void> resubmitProcess(@Valid @RequestBody ResubmitRequest request) {
        workflowEngine.resubmitProcess(request);
        return ApiResult.success();
    }

    /**
     * 查询流程实例详情
     */
    @GetMapping("/instances/{instanceId}")
    public ApiResult<InstanceDetail> getInstanceDetail(@PathVariable Long instanceId) {
        return ApiResult.success(workflowQuery.getInstanceDetail(instanceId));
    }

    /**
     * 查询我的待办
     */
    @GetMapping("/todo")
    public ApiResult<Page<WfTask>> getMyTodoTasks(
            @RequestParam Long userId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResult.success(workflowQuery.getMyTodoTasks(userId, pageNum, pageSize));
    }

    /**
     * 查询我发起的流程
     */
    @GetMapping("/initiated")
    public ApiResult<Page<WfInstance>> getMyInitiatedInstances(
            @RequestParam Long userId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResult.success(workflowQuery.getMyInitiatedInstances(userId, pageNum, pageSize));
    }

    /**
     * 查询我审批过的流程
     */
    @GetMapping("/approved")
    public ApiResult<Page<WfInstance>> getMyApprovedInstances(
            @RequestParam Long userId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize) {
        return ApiResult.success(workflowQuery.getMyApprovedInstances(userId, pageNum, pageSize));
    }
}
