package com.approval.controller;

import com.approval.dto.ApprovalDTO;
import com.approval.dto.ProcessStartDTO;
import com.approval.dto.R;
import com.approval.entity.ApprovalComment;
import com.approval.entity.ProcessInstance;
import com.approval.entity.WfTask;
import com.approval.mapper.ApprovalCommentMapper;
import com.approval.service.ProcessEngineService;
import com.approval.service.TimeoutService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/process")
@RequiredArgsConstructor
public class ProcessController {

    private final ProcessEngineService engineService;
    private final ApprovalCommentMapper commentMapper;
    private final TimeoutService timeoutService;

    @PostMapping("/start")
    public R<ProcessInstance> start(@Valid @RequestBody ProcessStartDTO dto) {
        return R.ok(engineService.startProcess(dto));
    }

    @PostMapping("/approve")
    public R<Void> approve(@Valid @RequestBody ApprovalDTO dto) {
        engineService.approve(dto);
        return R.ok();
    }

    @PostMapping("/reject")
    public R<Void> reject(@Valid @RequestBody ApprovalDTO dto) {
        engineService.reject(dto);
        return R.ok();
    }

    @PostMapping("/transfer")
    public R<Void> transfer(@Valid @RequestBody ApprovalDTO dto) {
        engineService.transfer(dto);
        return R.ok();
    }

    @PostMapping("/withdraw")
    public R<Void> withdraw(@RequestParam Long instanceId,
                            @RequestParam Long operatorId,
                            @RequestParam(required = false) String operatorName) {
        engineService.withdraw(instanceId, operatorId, operatorName);
        return R.ok();
    }

    @GetMapping("/{instanceId}")
    public R<ProcessInstance> getInstance(@PathVariable Long instanceId) {
        return R.ok(engineService.getInstance(instanceId));
    }

    @GetMapping("/{instanceId}/tasks")
    public R<List<WfTask>> getTasks(@PathVariable Long instanceId) {
        return R.ok(engineService.getTasksByInstance(instanceId));
    }

    @GetMapping("/{instanceId}/comments")
    public R<List<ApprovalComment>> getComments(@PathVariable Long instanceId) {
        List<ApprovalComment> comments = commentMapper.selectList(
                new LambdaQueryWrapper<ApprovalComment>()
                        .eq(ApprovalComment::getInstanceId, instanceId)
                        .orderByAsc(ApprovalComment::getCreatedAt));
        return R.ok(comments);
    }

    @GetMapping("/pending")
    public R<List<WfTask>> getPendingTasks(@RequestParam Long assigneeId) {
        return R.ok(engineService.getPendingTasks(assigneeId));
    }

    @GetMapping("/overdue")
    public R<List<WfTask>> getOverdueTasks() {
        return R.ok(timeoutService.getOverdueTasks());
    }
}
