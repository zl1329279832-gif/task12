package com.example.workflow.service;

import com.example.workflow.enums.ApproverType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 审批人解析器
 * 根据审批人类型解析具体的审批人列表
 */
@Slf4j
@Component
public class ApproverResolver {

    private final JdbcTemplate jdbcTemplate;

    public ApproverResolver(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 解析审批人
     * @param approverType 审批人类型
     * @param approverValue 审批人值（角色名/用户ID等）
     * @param initiatorId 发起人ID
     * @param initiatorDeptId 发起人部门ID
     * @param formData 表单数据
     * @return 审批人ID列表
     */
    public List<Long> resolve(String approverType, String approverValue,
                               Long initiatorId, Long initiatorDeptId,
                               Map<String, Object> formData) {
        ApproverType type = ApproverType.valueOf(approverType);

        return switch (type) {
            case ROLE -> resolveByRole(approverValue);
            case DEPT_HEAD -> resolveDeptHead(initiatorDeptId);
            case SUPERIOR -> resolveSuperior(initiatorId);
            case SPECIFIED -> resolveSpecified(approverValue);
            case FORM_FIELD -> resolveFromFormField(formData, approverValue);
        };
    }

    /**
     * 根据角色解析审批人
     */
    private List<Long> resolveByRole(String roleName) {
        String sql = "SELECT id FROM sys_user WHERE roles LIKE ?";
        return jdbcTemplate.queryForList(sql, Long.class, "%" + roleName + "%");
    }

    /**
     * 解析部门负责人
     */
    private List<Long> resolveDeptHead(Long deptId) {
        if (deptId == null) {
            log.warn("发起人部门ID为空，无法解析部门负责人");
            return Collections.emptyList();
        }

        String sql = "SELECT leader_id FROM sys_dept WHERE id = ?";
        List<Long> leaders = jdbcTemplate.queryForList(sql, Long.class, deptId);
        return leaders.isEmpty() ? Collections.emptyList() : leaders;
    }

    /**
     * 解析发起人上级
     */
    private List<Long> resolveSuperior(Long initiatorId) {
        String sql = "SELECT superior_id FROM sys_user WHERE id = ?";
        List<Long> superiors = jdbcTemplate.queryForList(sql, Long.class, initiatorId);

        if (superiors.isEmpty() || superiors.get(0) == null) {
            log.warn("发起人 {} 无上级", initiatorId);
            return Collections.emptyList();
        }

        return superiors;
    }

    /**
     * 指定人员
     */
    private List<Long> resolveSpecified(String userIds) {
        List<Long> result = new ArrayList<>();
        for (String id : userIds.split(",")) {
            try {
                result.add(Long.parseLong(id.trim()));
            } catch (NumberFormatException e) {
                log.warn("无效的用户ID: {}", id);
            }
        }
        return result;
    }

    /**
     * 从表单字段解析审批人
     */
    private List<Long> resolveFromFormField(Map<String, Object> formData, String fieldCode) {
        Object value = formData.get(fieldCode);
        if (value == null) {
            log.warn("表单字段 {} 为空", fieldCode);
            return Collections.emptyList();
        }

        return resolveSpecified(value.toString());
    }

    /**
     * 查询用户的直属上级ID
     */
    public Long findSuperiorId(Long userId) {
        List<Long> superiors = resolveSuperior(userId);
        return superiors.isEmpty() ? null : superiors.get(0);
    }
}
