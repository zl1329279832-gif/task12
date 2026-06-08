package com.approval.controller;

import com.approval.dto.R;
import com.approval.entity.AuditLog;
import com.approval.mapper.AuditLogMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/audit")
@RequiredArgsConstructor
public class AuditLogController {

    private final AuditLogMapper auditLogMapper;

    @GetMapping("/instance/{instanceId}")
    public R<List<AuditLog>> byInstance(@PathVariable Long instanceId) {
        List<AuditLog> logs = auditLogMapper.selectList(
                new LambdaQueryWrapper<AuditLog>()
                        .eq(AuditLog::getInstanceId, instanceId)
                        .orderByAsc(AuditLog::getCreatedAt));
        return R.ok(logs);
    }

    @GetMapping("/template/{templateId}")
    public R<List<AuditLog>> byTemplate(@PathVariable Long templateId) {
        List<AuditLog> logs = auditLogMapper.selectList(
                new LambdaQueryWrapper<AuditLog>()
                        .eq(AuditLog::getTemplateId, templateId)
                        .orderByAsc(AuditLog::getCreatedAt));
        return R.ok(logs);
    }
}
