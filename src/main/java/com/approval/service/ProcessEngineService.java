package com.approval.service;

import com.approval.config.BizException;
import com.approval.dto.ApprovalDTO;
import com.approval.dto.ProcessStartDTO;
import com.approval.entity.*;
import com.approval.enums.ApprovalAction;
import com.approval.enums.ProcessStatus;
import com.approval.enums.TaskStatus;
import com.approval.mapper.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProcessEngineService {

    private final ProcessTemplateMapper templateMapper;
    private final TemplateVersionMapper versionMapper;
    private final ProcessInstanceMapper instanceMapper;
    private final WfTaskMapper taskMapper;
    private final ApprovalCommentMapper commentMapper;
    private final TemplateService templateService;
    private final ConditionService conditionService;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    @Transactional
    public ProcessInstance startProcess(ProcessStartDTO dto) {
        ProcessTemplate template = templateService.getByKey(dto.getTemplateKey());
        if (!"PUBLISHED".equals(template.getStatus())) {
            throw new BizException("模板未发布，无法发起流程");
        }

        TemplateVersion version = templateService.getLatestVersion(template.getId());

        // 创建流程实例，冻结当前版本
        ProcessInstance instance = new ProcessInstance();
        instance.setInstanceNo(generateInstanceNo());
        instance.setTemplateId(template.getId());
        instance.setTemplateVersionId(version.getId());
        instance.setTitle(dto.getTitle());
        instance.setStatus(ProcessStatus.RUNNING.name());
        instance.setInitiatorId(dto.getInitiatorId());
        instance.setInitiatorName(dto.getInitiatorName());
        instance.setDeptId(dto.getDeptId());
        instance.setStartedAt(LocalDateTime.now());
        instance.setCreatedAt(LocalDateTime.now());
        instance.setUpdatedAt(LocalDateTime.now());

        try {
            instance.setFormData(objectMapper.writeValueAsString(dto.getFormData()));
        } catch (Exception e) {
            throw new BizException("表单数据序列化失败");
        }

        instanceMapper.insert(instance);

        // 解析节点快照，找到 START 节点并自动流转
        List<TemplateService.NodeSnapshot> nodes = parseNodeSchema(version.getNodeSchema());
        TemplateService.NodeSnapshot startNode = nodes.stream()
                .filter(n -> "START".equals(n.getNodeType()))
                .findFirst()
                .orElseThrow(() -> new BizException("流程缺少开始节点"));

        Map<String, Object> formData = dto.getFormData();
        moveToNextNode(instance, startNode.getNextNodeKey(), nodes, formData);

        auditService.log(instance.getId(), template.getId(), "START_PROCESS",
                "发起流程: " + dto.getTitle(), dto.getInitiatorId(), dto.getInitiatorName());

        return instance;
    }

    @Transactional
    public void approve(ApprovalDTO dto) {
        WfTask task = validateAndGetTask(dto.getTaskId(), dto.getOperatorId());
        ProcessInstance instance = instanceMapper.selectById(task.getInstanceId());
        if (instance == null || !ProcessStatus.RUNNING.name().equals(instance.getStatus())) {
            throw new BizException("流程实例不存在或已结束");
        }

        task.setStatus(TaskStatus.APPROVED.name());
        task.setRemark(dto.getComment());
        task.setHandledAt(LocalDateTime.now());
        task.setUpdatedAt(LocalDateTime.now());
        taskMapper.updateById(task);

        recordComment(instance.getId(), task.getId(), task.getNodeKey(),
                ApprovalAction.APPROVE.name(), dto.getComment(), dto.getOperatorId(), dto.getOperatorName());

        TemplateVersion version = versionMapper.selectById(instance.getTemplateVersionId());
        List<TemplateService.NodeSnapshot> nodes = parseNodeSchema(version.getNodeSchema());
        TemplateService.NodeSnapshot currentNode = findNode(nodes, task.getNodeKey());

        String taskType = task.getTaskType();
        boolean shouldAdvance = false;

        if ("OR_SIGN".equals(taskType)) {
            // 或签：一人通过即流转，取消同节点其他待办任务
            cancelPendingTasks(instance.getId(), task.getNodeKey(), task.getId());
            shouldAdvance = true;
        } else if ("COUNTERSIGN".equals(taskType)) {
            // 会签：检查同节点所有任务是否都已通过
            long pending = taskMapper.selectCount(
                    new LambdaQueryWrapper<WfTask>()
                            .eq(WfTask::getInstanceId, instance.getId())
                            .eq(WfTask::getNodeKey, task.getNodeKey())
                            .eq(WfTask::getStatus, TaskStatus.PENDING.name()));
            shouldAdvance = (pending == 0);
        } else {
            shouldAdvance = true;
        }

        if (shouldAdvance && currentNode != null) {
            Map<String, Object> formData = parseFormData(instance.getFormData());
            moveToNextNode(instance, currentNode.getNextNodeKey(), nodes, formData);
        }

        auditService.log(instance.getId(), instance.getTemplateId(), "APPROVE",
                "审批通过 节点=" + task.getNodeKey(), dto.getOperatorId(), dto.getOperatorName());
    }

    @Transactional
    public void reject(ApprovalDTO dto) {
        WfTask task = validateAndGetTask(dto.getTaskId(), dto.getOperatorId());
        ProcessInstance instance = instanceMapper.selectById(task.getInstanceId());
        if (instance == null || !ProcessStatus.RUNNING.name().equals(instance.getStatus())) {
            throw new BizException("流程实例不存在或已结束");
        }

        task.setStatus(TaskStatus.REJECTED.name());
        task.setRemark(dto.getComment());
        task.setHandledAt(LocalDateTime.now());
        task.setUpdatedAt(LocalDateTime.now());
        taskMapper.updateById(task);

        recordComment(instance.getId(), task.getId(), task.getNodeKey(),
                ApprovalAction.REJECT.name(), dto.getComment(), dto.getOperatorId(), dto.getOperatorName());

        // 取消同节点其他待办任务
        cancelPendingTasks(instance.getId(), task.getNodeKey(), task.getId());

        if (dto.getTargetNodeKey() != null) {
            // 驳回到指定节点
            TemplateVersion version = versionMapper.selectById(instance.getTemplateVersionId());
            List<TemplateService.NodeSnapshot> nodes = parseNodeSchema(version.getNodeSchema());
            Map<String, Object> formData = parseFormData(instance.getFormData());
            moveToNextNode(instance, dto.getTargetNodeKey(), nodes, formData);

            auditService.log(instance.getId(), instance.getTemplateId(), "REJECT_TO_NODE",
                    "驳回到节点: " + dto.getTargetNodeKey(), dto.getOperatorId(), dto.getOperatorName());
        } else {
            // 直接驳回终止
            instance.setStatus(ProcessStatus.REJECTED.name());
            instance.setFinishedAt(LocalDateTime.now());
            instance.setUpdatedAt(LocalDateTime.now());
            instanceMapper.updateById(instance);

            auditService.log(instance.getId(), instance.getTemplateId(), "REJECT",
                    "驳回终止流程", dto.getOperatorId(), dto.getOperatorName());
        }
    }

    @Transactional
    public void transfer(ApprovalDTO dto) {
        if (dto.getTransferToUserId() == null) {
            throw new BizException("转交目标人不能为空");
        }

        WfTask task = validateAndGetTask(dto.getTaskId(), dto.getOperatorId());
        ProcessInstance instance = instanceMapper.selectById(task.getInstanceId());
        if (instance == null || !ProcessStatus.RUNNING.name().equals(instance.getStatus())) {
            throw new BizException("流程实例不存在或已结束");
        }

        task.setStatus(TaskStatus.TRANSFERRED.name());
        task.setRemark(dto.getComment());
        task.setHandledAt(LocalDateTime.now());
        task.setUpdatedAt(LocalDateTime.now());
        taskMapper.updateById(task);

        // 创建新任务给转交人
        WfTask newTask = new WfTask();
        newTask.setInstanceId(instance.getId());
        newTask.setNodeKey(task.getNodeKey());
        newTask.setNodeName(task.getNodeName());
        newTask.setTaskType(task.getTaskType());
        newTask.setAssigneeId(dto.getTransferToUserId());
        newTask.setAssigneeName(dto.getTransferToUserName());
        newTask.setStatus(TaskStatus.PENDING.name());
        newTask.setTransferredFrom(dto.getOperatorId());
        newTask.setDeadline(task.getDeadline());
        newTask.setCreatedAt(LocalDateTime.now());
        newTask.setUpdatedAt(LocalDateTime.now());
        taskMapper.insert(newTask);

        recordComment(instance.getId(), task.getId(), task.getNodeKey(),
                ApprovalAction.TRANSFER.name(),
                "转交给 " + dto.getTransferToUserName() + ": " + dto.getComment(),
                dto.getOperatorId(), dto.getOperatorName());

        auditService.log(instance.getId(), instance.getTemplateId(), "TRANSFER",
                "转交任务给 " + dto.getTransferToUserName(), dto.getOperatorId(), dto.getOperatorName());
    }

    @Transactional
    public void withdraw(Long instanceId, Long operatorId, String operatorName) {
        ProcessInstance instance = instanceMapper.selectById(instanceId);
        if (instance == null) {
            throw new BizException("流程实例不存在");
        }
        if (!instance.getInitiatorId().equals(operatorId)) {
            throw new BizException("只有发起人可以撤回流程");
        }
        if (!ProcessStatus.RUNNING.name().equals(instance.getStatus())) {
            throw new BizException("流程已结束，无法撤回");
        }

        // 检查是否有任务已被处理
        long handled = taskMapper.selectCount(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getInstanceId, instanceId)
                        .ne(WfTask::getStatus, TaskStatus.PENDING.name())
                        .ne(WfTask::getStatus, TaskStatus.CANCELLED.name()));
        if (handled > 0) {
            throw new BizException("已有审批人处理，无法撤回");
        }

        // 取消所有待办任务
        List<WfTask> pendingTasks = taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getInstanceId, instanceId)
                        .eq(WfTask::getStatus, TaskStatus.PENDING.name()));
        for (WfTask t : pendingTasks) {
            t.setStatus(TaskStatus.CANCELLED.name());
            t.setUpdatedAt(LocalDateTime.now());
            taskMapper.updateById(t);
        }

        instance.setStatus(ProcessStatus.CANCELLED.name());
        instance.setFinishedAt(LocalDateTime.now());
        instance.setUpdatedAt(LocalDateTime.now());
        instanceMapper.updateById(instance);

        recordComment(instance.getId(), null, null, ApprovalAction.WITHDRAW.name(),
                "发起人撤回", operatorId, operatorName);

        auditService.log(instanceId, instance.getTemplateId(), "WITHDRAW",
                "发起人撤回流程", operatorId, operatorName);
    }

    public ProcessInstance getInstance(Long instanceId) {
        ProcessInstance instance = instanceMapper.selectById(instanceId);
        if (instance == null) {
            throw new BizException("流程实例不存在");
        }
        return instance;
    }

    public List<WfTask> getTasksByInstance(Long instanceId) {
        return taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getInstanceId, instanceId)
                        .orderByAsc(WfTask::getCreatedAt));
    }

    public List<WfTask> getPendingTasks(Long assigneeId) {
        return taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getAssigneeId, assigneeId)
                        .eq(WfTask::getStatus, TaskStatus.PENDING.name())
                        .orderByDesc(WfTask::getCreatedAt));
    }

    // ---- 内部流转逻辑 ----

    private void moveToNextNode(ProcessInstance instance, String nextNodeKey,
                                List<TemplateService.NodeSnapshot> nodes,
                                Map<String, Object> formData) {
        if (nextNodeKey == null) {
            finishProcess(instance, ProcessStatus.APPROVED);
            return;
        }

        TemplateService.NodeSnapshot nextNode = findNode(nodes, nextNodeKey);
        if (nextNode == null) {
            throw new BizException("节点不存在: " + nextNodeKey);
        }

        switch (nextNode.getNodeType()) {
            case "END" -> finishProcess(instance, ProcessStatus.APPROVED);
            case "CONDITION" -> {
                String targetKey = conditionService.evaluate(nextNode.getConditionRules(), formData);
                if (targetKey == null) {
                    // 条件都不满足，走默认
                    targetKey = nextNode.getNextNodeKey();
                }
                if (targetKey == null) {
                    throw new BizException("条件节点无法确定下一步: " + nextNodeKey);
                }
                moveToNextNode(instance, targetKey, nodes, formData);
            }
            case "APPROVAL" -> {
                createTasks(instance, nextNode);
                instance.setCurrentNodeKey(nextNodeKey);
                instance.setUpdatedAt(LocalDateTime.now());
                instanceMapper.updateById(instance);
            }
            default -> throw new BizException("未知节点类型: " + nextNode.getNodeType());
        }
    }

    private void createTasks(ProcessInstance instance, TemplateService.NodeSnapshot node) {
        String approveType = node.getApproveType() != null ? node.getApproveType() : "SEQUENTIAL";
        String assigneeType = node.getAssigneeType();
        String assigneeValue = node.getAssigneeValue();

        if (assigneeValue == null || assigneeValue.isEmpty()) {
            throw new BizException("节点 " + node.getNodeKey() + " 未配置审批人");
        }

        // 解析审批人ID列表（逗号分隔）
        String[] assigneeIds = assigneeValue.split(",");
        for (String idStr : assigneeIds) {
            WfTask task = new WfTask();
            task.setInstanceId(instance.getId());
            task.setNodeKey(node.getNodeKey());
            task.setNodeName(node.getNodeName());
            task.setTaskType(approveType);
            task.setAssigneeId(Long.parseLong(idStr.trim()));
            task.setAssigneeName(resolveAssigneeName(assigneeType, idStr.trim()));
            task.setStatus(TaskStatus.PENDING.name());
            task.setCreatedAt(LocalDateTime.now());
            task.setUpdatedAt(LocalDateTime.now());

            if (node.getTimeoutHours() != null && node.getTimeoutHours() > 0) {
                task.setDeadline(LocalDateTime.now().plusHours(node.getTimeoutHours()));
            }

            taskMapper.insert(task);
        }
    }

    private void finishProcess(ProcessInstance instance, ProcessStatus status) {
        instance.setStatus(status.name());
        instance.setCurrentNodeKey(null);
        instance.setFinishedAt(LocalDateTime.now());
        instance.setUpdatedAt(LocalDateTime.now());
        instanceMapper.updateById(instance);
    }

    private void cancelPendingTasks(Long instanceId, String nodeKey, Long excludeTaskId) {
        List<WfTask> tasks = taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getInstanceId, instanceId)
                        .eq(WfTask::getNodeKey, nodeKey)
                        .eq(WfTask::getStatus, TaskStatus.PENDING.name())
                        .ne(WfTask::getId, excludeTaskId));
        for (WfTask t : tasks) {
            t.setStatus(TaskStatus.CANCELLED.name());
            t.setUpdatedAt(LocalDateTime.now());
            taskMapper.updateById(t);
        }
    }

    private WfTask validateAndGetTask(Long taskId, Long operatorId) {
        WfTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BizException("任务不存在");
        }
        if (!TaskStatus.PENDING.name().equals(task.getStatus())) {
            throw new BizException("任务已处理");
        }
        if (!task.getAssigneeId().equals(operatorId)) {
            throw new BizException("无权操作此任务");
        }
        return task;
    }

    private void recordComment(Long instanceId, Long taskId, String nodeKey,
                               String action, String comment, Long operatorId, String operatorName) {
        ApprovalComment c = new ApprovalComment();
        c.setInstanceId(instanceId);
        c.setTaskId(taskId);
        c.setNodeKey(nodeKey);
        c.setAction(action);
        c.setRemark(comment);
        c.setOperatorId(operatorId);
        c.setOperatorName(operatorName);
        c.setCreatedAt(LocalDateTime.now());
        commentMapper.insert(c);
    }

    private TemplateService.NodeSnapshot findNode(List<TemplateService.NodeSnapshot> nodes, String nodeKey) {
        return nodes.stream()
                .filter(n -> n.getNodeKey().equals(nodeKey))
                .findFirst()
                .orElse(null);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseFormData(String formDataJson) {
        try {
            return objectMapper.readValue(formDataJson, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            throw new BizException("解析表单数据失败");
        }
    }

    private List<TemplateService.NodeSnapshot> parseNodeSchema(String nodeSchema) {
        try {
            return objectMapper.readValue(nodeSchema,
                    new TypeReference<List<TemplateService.NodeSnapshot>>() {});
        } catch (Exception e) {
            throw new BizException("解析节点快照失败");
        }
    }

    private String resolveAssigneeName(String assigneeType, String assigneeId) {
        // 简化实现，实际应查询用户系统
        return switch (assigneeType) {
            case "ROLE" -> "角色用户_" + assigneeId;
            case "DEPT_HEAD" -> "部门负责人_" + assigneeId;
            case "SUPERIOR" -> "上级_" + assigneeId;
            default -> "用户_" + assigneeId;
        };
    }

    private String generateInstanceNo() {
        return "WF" + System.currentTimeMillis() + UUID.randomUUID().toString().substring(0, 4).toUpperCase();
    }
}
