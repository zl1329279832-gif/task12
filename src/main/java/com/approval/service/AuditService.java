package com.approval.service;

import com.approval.entity.AuditLog;
import com.approval.mapper.AuditLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogMapper auditLogMapper;

    public void log(Long instanceId, Long templateId, String action, String detail,
                    Long operatorId, String operatorName) {
        AuditLog log = new AuditLog();
        log.setInstanceId(instanceId);
        log.setTemplateId(templateId);
        log.setAction(action);
        log.setDetail(detail);
        log.setOperatorId(operatorId);
        log.setOperatorName(operatorName);
        log.setCreatedAt(LocalDateTime.now());
        auditLogMapper.insert(log);
    }
}
