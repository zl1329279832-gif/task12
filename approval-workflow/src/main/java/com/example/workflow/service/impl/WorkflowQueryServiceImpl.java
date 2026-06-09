package com.example.workflow.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.workflow.domain.entity.*;
import com.example.workflow.dto.response.InstanceDetail;
import com.example.workflow.mapper.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 工作流查询服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowQueryServiceImpl {

    private final WfInstanceMapper instanceMapper;
    private final WfTaskMapper taskMapper;
    private final WfFormDataMapper formDataMapper;
    private final WfApprovalCommentMapper commentMapper;
    private final WfTemplateMapper templateMapper;
    private final WfTemplateVersionMapper versionMapper;

    /**
     * 查询流程实例详情
     */
    public InstanceDetail getInstanceDetail(Long instanceId) {
        WfInstance instance = instanceMapper.selectById(instanceId);
        if (instance == null) {
            return null;
        }

        InstanceDetail detail = new InstanceDetail();
        detail.setInstanceId(instance.getId());
        detail.setInstanceNo(instance.getInstanceNo());
        detail.setTitle(instance.getTitle());
        detail.setStatus(instance.getStatus());
        detail.setCurrentNodeId(instance.getCurrentNodeId());
        detail.setCurrentNodeName(instance.getCurrentNodeName());
        detail.setInitiatorId(instance.getInitiatorId());
        detail.setInitiatorName(instance.getInitiatorName());
        detail.setCreateTime(instance.getCreateTime());
        detail.setFinishTime(instance.getFinishTime());

        // 查询模板信息
        WfTemplate template = templateMapper.selectById(instance.getTemplateId());
        if (template != null) {
            detail.setTemplateCode(template.getTemplateCode());
            detail.setTemplateName(template.getTemplateName());
        }

        WfTemplateVersion version = versionMapper.selectById(instance.getTemplateVersionId());
        if (version != null) {
            detail.setTemplateVersion(version.getVersion());
            detail.setFormConfig(version.getFormConfig());
            detail.setProcessDefinition(version.getProcessDefinition());
        }
        detail.setFormDataSnapshot(instance.getFormDataSnapshot());

        // 查询表单数据
        List<WfFormData> formDataList = formDataMapper.selectList(
                new LambdaQueryWrapper<WfFormData>()
                        .eq(WfFormData::getInstanceId, instanceId)
        );
        detail.setFormDataList(formDataList);

        // 查询待办任务
        List<WfTask> pendingTasks = taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getInstanceId, instanceId)
                        .eq(WfTask::getStatus, "PENDING")
        );
        detail.setPendingTasks(pendingTasks);

        // 查询审批记录
        List<WfApprovalComment> comments = commentMapper.selectList(
                new LambdaQueryWrapper<WfApprovalComment>()
                        .eq(WfApprovalComment::getInstanceId, instanceId)
                        .orderByAsc(WfApprovalComment::getCreateTime)
        );
        detail.setApprovalRecords(comments.stream().map(c -> {
            InstanceDetail.ApprovalRecord record = new InstanceDetail.ApprovalRecord();
            record.setNodeName(c.getNodeName());
            record.setOperatorName(c.getOperatorName());
            record.setActionType(c.getActionType());
            record.setComment(c.getContent());
            record.setOperateTime(c.getCreateTime());
            return record;
        }).collect(Collectors.toList()));

        return detail;
    }

    /**
     * 查询我的待办
     */
    public Page<WfTask> getMyTodoTasks(Long userId, int pageNum, int pageSize) {
        Page<WfTask> page = new Page<>(pageNum, pageSize);
        return taskMapper.selectPage(page,
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getApproverId, userId)
                        .eq(WfTask::getStatus, "PENDING")
                        .orderByAsc(WfTask::getCreateTime)
        );
    }

    /**
     * 查询我发起的流程
     */
    public Page<WfInstance> getMyInitiatedInstances(Long userId, int pageNum, int pageSize) {
        Page<WfInstance> page = new Page<>(pageNum, pageSize);
        return instanceMapper.selectPage(page,
                new LambdaQueryWrapper<WfInstance>()
                        .eq(WfInstance::getInitiatorId, userId)
                        .orderByDesc(WfInstance::getCreateTime)
        );
    }

    /**
     * 查询我审批过的流程
     */
    public Page<WfInstance> getMyApprovedInstances(Long userId, int pageNum, int pageSize) {
        // 先查询审批过的任务
        List<WfTask> tasks = taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getApproverId, userId)
                        .in(WfTask::getStatus, "APPROVED", "REJECTED")
        );

        List<Long> instanceIds = tasks.stream()
                .map(WfTask::getInstanceId)
                .distinct()
                .collect(Collectors.toList());

        if (instanceIds.isEmpty()) {
            return new Page<>(pageNum, pageSize);
        }

        Page<WfInstance> page = new Page<>(pageNum, pageSize);
        return instanceMapper.selectPage(page,
                new LambdaQueryWrapper<WfInstance>()
                        .in(WfInstance::getId, instanceIds)
                        .orderByDesc(WfInstance::getCreateTime)
        );
    }
}
