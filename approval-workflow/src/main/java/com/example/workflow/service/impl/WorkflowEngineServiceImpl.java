package com.example.workflow.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.workflow.domain.entity.*;
import com.example.workflow.dto.request.ApproveRequest;
import com.example.workflow.dto.request.ResubmitRequest;
import com.example.workflow.dto.request.StartProcessRequest;
import com.example.workflow.dto.response.InstanceDetail;
import com.example.workflow.enums.*;
import com.example.workflow.exception.BusinessException;
import com.example.workflow.mapper.*;
import com.example.workflow.service.ApproverResolver;
import com.example.workflow.service.ConditionEvaluator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 流程引擎核心服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowEngineServiceImpl {

    private final WfTemplateMapper templateMapper;
    private final WfTemplateVersionMapper versionMapper;
    private final WfInstanceMapper instanceMapper;
    private final WfTaskMapper taskMapper;
    private final WfFormDataMapper formDataMapper;
    private final WfApprovalCommentMapper commentMapper;
    private final WfAuditLogMapper auditLogMapper;
    private final ConditionEvaluator conditionEvaluator;
    private final ApproverResolver approverResolver;
    private final RedisTemplate<String, Object> redisTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 发起流程
     */
    @Transactional(rollbackFor = Exception.class)
    public Long startProcess(StartProcessRequest request) {
        log.info("发起流程: templateCode={}, initiator={}", request.getTemplateCode(), request.getInitiatorId());

        // 1. 查询模板
        WfTemplate template = templateMapper.selectOne(
                new LambdaQueryWrapper<WfTemplate>()
                        .eq(WfTemplate::getTemplateCode, request.getTemplateCode())
                        .eq(WfTemplate::getStatus, TemplateStatus.PUBLISHED.getCode())
        );
        if (template == null) {
            throw new BusinessException("模板不存在或未发布");
        }

        // 2. 获取当前版本（冻结快照）
        WfTemplateVersion version = versionMapper.selectOne(
                new LambdaQueryWrapper<WfTemplateVersion>()
                        .eq(WfTemplateVersion::getTemplateId, template.getId())
                        .eq(WfTemplateVersion::getVersion, template.getCurrentVersion())
                        .eq(WfTemplateVersion::getStatus, "PUBLISHED")
        );
        if (version == null) {
            throw new BusinessException("模板版本不存在");
        }

        // 3. 创建流程实例
        WfInstance instance = new WfInstance();
        instance.setTemplateId(template.getId());
        instance.setTemplateVersionId(version.getId());
        instance.setInstanceNo(generateInstanceNo(template.getTemplateCode()));
        instance.setTitle(request.getTitle());
        instance.setInitiatorId(request.getInitiatorId());
        instance.setInitiatorDeptId(request.getInitiatorDeptId());
        instance.setStatus(InstanceStatus.RUNNING.getCode());

        // 填充表单数据快照
        if (request.getFormDataList() != null && !request.getFormDataList().isEmpty()) {
            try {
                Map<String, Object> formDataMap = buildFormDataMap(request.getFormDataList());
                instance.setFormDataSnapshot(objectMapper.writeValueAsString(formDataMap));
            } catch (Exception e) {
                log.warn("序列化表单数据快照失败", e);
            }
        }

        instanceMapper.insert(instance);

        // 4. 保存表单数据
        if (request.getFormDataList() != null) {
            for (WfFormData formData : request.getFormDataList()) {
                formData.setInstanceId(instance.getId());
                formDataMapper.insert(formData);
            }
        }

        // 5. 解析流程定义，创建初始任务
        try {
            JsonNode processDef = objectMapper.readTree(version.getProcessDefinition());
            JsonNode startNode = findStartNode(processDef);
            if (startNode == null) {
                throw new BusinessException("流程定义缺少开始节点");
            }

            // 流转到第一个审批节点
            JsonNode firstApprovalNode = getNextNode(processDef, startNode.get("id").asText(), buildFormDataMap(request.getFormDataList()));
            if (firstApprovalNode != null && !"END".equals(firstApprovalNode.get("type").asText())) {
                createTasksForNode(instance, firstApprovalNode, request.getInitiatorId(),
                        request.getInitiatorDeptId(), buildFormDataMap(request.getFormDataList()));
            } else {
                // 没有审批节点，直接完成
                completeInstance(instance);
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("解析流程定义失败", e);
            throw new BusinessException("流程定义格式错误: " + e.getMessage());
        }

        // 6. 记录审计日志
        saveAuditLog(instance.getId(), template.getId(), version.getId(),
                request.getInitiatorId(), ActionType.SUBMIT.getCode(), "发起流程: " + request.getTitle());

        // 7. 缓存实例信息
        cacheInstance(instance);

        log.info("流程发起成功: instanceId={}, instanceNo={}", instance.getId(), instance.getInstanceNo());
        return instance.getId();
    }

    /**
     * 审批操作
     */
    @Transactional(rollbackFor = Exception.class)
    public void approve(ApproveRequest request) {
        log.info("审批操作: taskId={}, action={}", request.getTaskId(), request.getActionType());

        WfTask task = taskMapper.selectById(request.getTaskId());
        if (task == null) {
            throw new BusinessException("任务不存在");
        }
        if (!TaskStatus.PENDING.getCode().equals(task.getStatus())) {
            throw new BusinessException("任务状态不正确，当前状态: " + task.getStatus());
        }

        WfInstance instance = instanceMapper.selectById(task.getInstanceId());
        if (instance == null || !InstanceStatus.RUNNING.getCode().equals(instance.getStatus())) {
            throw new BusinessException("流程实例不存在或已结束");
        }

        ActionType actionType = ActionType.valueOf(request.getActionType());

        switch (actionType) {
            case APPROVE -> handleApprove(task, instance, request);
            case REJECT -> handleReject(task, instance, request);
            case DELEGATE -> handleDelegate(task, instance, request);
            case WITHDRAW -> handleWithdraw(task, instance, request);
            case ADD_SIGN -> handleAddSign(task, instance, request);
            default -> throw new BusinessException("不支持的操作类型: " + actionType);
        }
    }

    /**
     * 重新提交流程（撤回后重提，使用冻结的模板版本）
     */
    @Transactional(rollbackFor = Exception.class)
    public void resubmitProcess(ResubmitRequest request) {
        log.info("重新提交流程: instanceId={}, initiator={}", request.getInstanceId(), request.getInitiatorId());

        // 1. 校验实例
        WfInstance instance = instanceMapper.selectById(request.getInstanceId());
        if (instance == null) {
            throw new BusinessException("流程实例不存在");
        }
        if (!InstanceStatus.CANCELLED.getCode().equals(instance.getStatus())) {
            throw new BusinessException("只有已撤回的流程可以重新提交");
        }
        if (!instance.getInitiatorId().equals(request.getInitiatorId())) {
            throw new BusinessException("只有发起人可以重新提交");
        }

        // 2. 可选更新表单数据（保持冻结的模板版本不变！）
        if (request.getFormDataList() != null && !request.getFormDataList().isEmpty()) {
            formDataMapper.delete(new LambdaQueryWrapper<WfFormData>()
                    .eq(WfFormData::getInstanceId, instance.getId()));
            for (WfFormData formData : request.getFormDataList()) {
                formData.setId(null);
                formData.setInstanceId(instance.getId());
                formDataMapper.insert(formData);
            }
            try {
                Map<String, Object> formDataMap = buildFormDataMap(request.getFormDataList());
                instance.setFormDataSnapshot(objectMapper.writeValueAsString(formDataMap));
            } catch (Exception e) {
                log.warn("更新表单数据快照失败", e);
            }
        }

        // 3. 更新标题（可选）
        if (request.getTitle() != null && !request.getTitle().isEmpty()) {
            instance.setTitle(request.getTitle());
        }

        // 4. 重置实例状态（用LambdaUpdateWrapper显式设置finishTime=null，updateById会跳过null字段）
        instance.setStatus(InstanceStatus.RUNNING.getCode());
        instance.setFinishTime(null);
        instanceMapper.update(instance,
                new LambdaUpdateWrapper<WfInstance>()
                        .eq(WfInstance::getId, instance.getId())
                        .set(WfInstance::getFinishTime, null));

        // 5. 从冻结版本读取流程定义，创建第一个节点的任务
        WfTemplateVersion version = versionMapper.selectById(instance.getTemplateVersionId());
        try {
            JsonNode processDef = objectMapper.readTree(version.getProcessDefinition());
            JsonNode startNode = findStartNode(processDef);
            Map<String, Object> formData = buildFormDataMapFromInstance(instance.getId());

            JsonNode firstApprovalNode = getNextNode(processDef, startNode.get("id").asText(), formData);
            if (firstApprovalNode != null && !"END".equals(firstApprovalNode.get("type").asText())) {
                createTasksForNode(instance, firstApprovalNode, instance.getInitiatorId(),
                        instance.getInitiatorDeptId(), formData);
            } else {
                completeInstance(instance);
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("重新提交流程失败", e);
            throw new BusinessException("重新提交流程失败: " + e.getMessage());
        }

        // 6. 审计日志
        saveAuditLog(instance.getId(), instance.getTemplateId(), instance.getTemplateVersionId(),
                request.getInitiatorId(), ActionType.RESUBMIT.getCode(), "重新提交流程: " + instance.getTitle());

        log.info("流程重新提交成功: instanceId={}", instance.getId());
    }

    /**
     * 处理通过
     */
    private void handleApprove(WfTask task, WfInstance instance, ApproveRequest request) {
        // 更新任务状态
        task.setStatus(TaskStatus.APPROVED.getCode());
        task.setApproverId(request.getApproverId());
        task.setComment(request.getComment());
        task.setHandleTime(LocalDateTime.now());
        taskMapper.updateById(task);

        // 保存审批意见
        saveComment(instance.getId(), task.getId(), task.getNodeId(), task.getNodeName(),
                request.getApproverId(), ActionType.APPROVE.getCode(), request.getComment(), null);

        // 获取当前节点审批类型
        String approvalType = getNodeApprovalType(instance, task.getNodeId());

        // 处理会签逻辑
        if ("COUNTERSIGN".equals(approvalType)) {
            // 更新会签计数
            task.setCountersignApproved(task.getCountersignApproved() + 1);
            taskMapper.updateById(task);

            // 检查是否所有人都已通过
            List<WfTask> nodeTasks = taskMapper.selectList(
                    new LambdaQueryWrapper<WfTask>()
                            .eq(WfTask::getInstanceId, instance.getId())
                            .eq(WfTask::getNodeId, task.getNodeId())
                            .eq(WfTask::getStatus, TaskStatus.APPROVED.getCode())
            );

            if (nodeTasks.size() < task.getCountersignTotal()) {
                log.info("会签未完成: {}/{}", nodeTasks.size(), task.getCountersignTotal());
                return; // 还有未审批的
            }
        } else {
            // OR_SIGN：取消同节点其他原始PENDING任务（非加签子任务）
            List<WfTask> siblingTasks = taskMapper.selectList(
                    new LambdaQueryWrapper<WfTask>()
                            .eq(WfTask::getInstanceId, instance.getId())
                            .eq(WfTask::getNodeId, task.getNodeId())
                            .eq(WfTask::getStatus, TaskStatus.PENDING.getCode())
                            .isNull(WfTask::getParentTaskId)
                            .ne(WfTask::getId, task.getId())
            );
            for (WfTask sibling : siblingTasks) {
                sibling.setStatus(TaskStatus.CANCELLED.getCode());
                sibling.setHandleTime(LocalDateTime.now());
                taskMapper.updateById(sibling);
            }
        }

        // 检查是否还有PENDING任务（含加签任务），有则暂不流转
        List<WfTask> remainingPending = taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getInstanceId, instance.getId())
                        .eq(WfTask::getNodeId, task.getNodeId())
                        .eq(WfTask::getStatus, TaskStatus.PENDING.getCode())
        );
        if (!remainingPending.isEmpty()) {
            log.info("节点仍有待办任务（含加签），暂不流转: pending={}", remainingPending.size());
            return;
        }

        // 流转到下一节点
        moveToNextNode(instance, task.getNodeId());

        saveAuditLog(instance.getId(), instance.getTemplateId(), instance.getTemplateVersionId(),
                request.getApproverId(), ActionType.APPROVE.getCode(), "审批通过: " + task.getNodeName());
    }

    /**
     * 处理驳回
     */
    private void handleReject(WfTask task, WfInstance instance, ApproveRequest request) {
        task.setStatus(TaskStatus.REJECTED.getCode());
        task.setApproverId(request.getApproverId());
        task.setComment(request.getComment());
        task.setHandleTime(LocalDateTime.now());
        taskMapper.updateById(task);

        // 取消该节点其他待办任务
        cancelPendingTasks(instance.getId(), task.getNodeId());

        saveComment(instance.getId(), task.getId(), task.getNodeId(), task.getNodeName(),
                request.getApproverId(), ActionType.REJECT.getCode(), request.getComment(),
                request.getTargetNodeId());

        // 驳回到指定节点或上一节点
        String targetNodeId = request.getTargetNodeId();
        if (targetNodeId == null || targetNodeId.isEmpty()) {
            targetNodeId = getPreviousNodeId(instance, task.getNodeId());
        }

        if (targetNodeId != null) {
            // 回退到目标节点
            instance.setCurrentNodeId(targetNodeId);
            instanceMapper.updateById(instance);
            createTasksForPreviousNode(instance, targetNodeId);
        } else {
            // 驳回到发起人
            instance.setStatus(InstanceStatus.TERMINATED.getCode());
            instance.setFinishTime(LocalDateTime.now());
            instanceMapper.updateById(instance);
        }

        saveAuditLog(instance.getId(), instance.getTemplateId(), instance.getTemplateVersionId(),
                request.getApproverId(), ActionType.REJECT.getCode(), "驳回: " + task.getNodeName());
    }

    /**
     * 处理转交
     */
    private void handleDelegate(WfTask task, WfInstance instance, ApproveRequest request) {
        if (request.getDelegateToUserId() == null) {
            throw new BusinessException("转交目标人不能为空");
        }

        // 原任务标记为已转交
        task.setStatus(TaskStatus.DELEGATED.getCode());
        task.setHandleTime(LocalDateTime.now());
        taskMapper.updateById(task);

        // 创建新任务
        WfTask newTask = new WfTask();
        newTask.setInstanceId(instance.getId());
        newTask.setNodeId(task.getNodeId());
        newTask.setNodeName(task.getNodeName());
        newTask.setTaskType(task.getTaskType());
        newTask.setApproverId(request.getDelegateToUserId());
        newTask.setApproverType("SPECIFIED");
        newTask.setStatus(TaskStatus.PENDING.getCode());
        newTask.setParentTaskId(task.getId());
        newTask.setTimeoutTime(calculateTimeoutTime());
        newTask.setIsTimeout(false);
        taskMapper.insert(newTask);

        saveComment(instance.getId(), task.getId(), task.getNodeId(), task.getNodeName(),
                request.getApproverId(), ActionType.DELEGATE.getCode(), request.getComment(), null);

        saveAuditLog(instance.getId(), instance.getTemplateId(), instance.getTemplateVersionId(),
                request.getApproverId(), ActionType.DELEGATE.getCode(), "转交给用户: " + request.getDelegateToUserId());
    }

    /**
     * 处理撤回
     */
    private void handleWithdraw(WfTask task, WfInstance instance, ApproveRequest request) {
        // 只有发起人可以撤回，且流程未结束
        if (!instance.getInitiatorId().equals(request.getApproverId())) {
            throw new BusinessException("只有发起人可以撤回");
        }

        // 取消所有待办任务
        cancelPendingTasks(instance.getId(), null);

        instance.setStatus(InstanceStatus.CANCELLED.getCode());
        instance.setFinishTime(LocalDateTime.now());
        instanceMapper.updateById(instance);

        saveComment(instance.getId(), task.getId(), task.getNodeId(), task.getNodeName(),
                request.getApproverId(), ActionType.WITHDRAW.getCode(), request.getComment(), null);

        saveAuditLog(instance.getId(), instance.getTemplateId(), instance.getTemplateVersionId(),
                request.getApproverId(), ActionType.WITHDRAW.getCode(), "撤回流程");
    }

    /**
     * 处理加签
     */
    private void handleAddSign(WfTask task, WfInstance instance, ApproveRequest request) {
        if (request.getAddSignUserIds() == null || request.getAddSignUserIds().isEmpty()) {
            throw new BusinessException("加签人员列表不能为空");
        }

        if (!task.getApproverId().equals(request.getApproverId())) {
            throw new BusinessException("只有当前审批人可以加签");
        }

        // 在同一节点创建新的PENDING任务
        for (Long addSignUserId : request.getAddSignUserIds()) {
            WfTask addSignTask = new WfTask();
            addSignTask.setInstanceId(instance.getId());
            addSignTask.setNodeId(task.getNodeId());
            addSignTask.setNodeName(task.getNodeName());
            addSignTask.setTaskType("APPROVAL");
            addSignTask.setApproverId(addSignUserId);
            addSignTask.setApproverType("SPECIFIED");
            addSignTask.setStatus(TaskStatus.PENDING.getCode());
            addSignTask.setParentTaskId(task.getId());
            addSignTask.setTimeoutTime(calculateTimeoutTime());
            addSignTask.setIsTimeout(false);
            taskMapper.insert(addSignTask);
        }

        // 保存审批意见
        String addSignUserStr = request.getAddSignUserIds().stream()
                .map(String::valueOf)
                .collect(Collectors.joining(","));
        saveComment(instance.getId(), task.getId(), task.getNodeId(), task.getNodeName(),
                request.getApproverId(), ActionType.ADD_SIGN.getCode(),
                request.getComment() != null ? request.getComment() : "加签给用户: " + addSignUserStr,
                null);

        saveAuditLog(instance.getId(), instance.getTemplateId(), instance.getTemplateVersionId(),
                request.getApproverId(), ActionType.ADD_SIGN.getCode(),
                "加签给用户: " + addSignUserStr);

        log.info("加签成功: taskId={}, addSignUsers={}", task.getId(), request.getAddSignUserIds());
    }

    /**
     * 超时任务检查（定时任务）
     */
    @Scheduled(fixedDelayString = "${workflow.timeout.check-interval:3600000}")
    @Transactional(rollbackFor = Exception.class)
    public void checkTimeoutTasks() {
        log.info("开始检查超时任务...");

        List<WfTask> overdueTasks = taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getStatus, TaskStatus.PENDING.getCode())
                        .le(WfTask::getTimeoutTime, LocalDateTime.now())
                        .and(w -> w.eq(WfTask::getIsTimeout, false).or().isNull(WfTask::getIsTimeout))
        );

        for (WfTask task : overdueTasks) {
            try {
                escalateTask(task);
            } catch (Exception e) {
                log.error("超时任务升级失败: taskId={}", task.getId(), e);
            }
        }

        log.info("超时检查完成，处理了 {} 个任务", overdueTasks.size());
    }

    /**
     * 超时升级任务
     */
    private void escalateTask(WfTask task) {
        // 1. 标记当前任务超时
        task.setIsTimeout(true);
        task.setStatus(TaskStatus.CANCELLED.getCode());
        task.setHandleTime(LocalDateTime.now());
        task.setComment("超时自动升级");
        taskMapper.updateById(task);

        // 2. 查找审批人的上级
        Long superiorId = approverResolver.findSuperiorId(task.getApproverId());

        if (superiorId == null) {
            log.warn("审批人 {} 无上级，无法升级超时任务 {}", task.getApproverId(), task.getId());
            return;
        }

        // 3. 创建升级任务
        WfTask escalatedTask = new WfTask();
        escalatedTask.setInstanceId(task.getInstanceId());
        escalatedTask.setNodeId(task.getNodeId());
        escalatedTask.setNodeName(task.getNodeName() + "(超时升级)");
        escalatedTask.setTaskType("APPROVAL");
        escalatedTask.setApproverId(superiorId);
        escalatedTask.setApproverType("SUPERIOR");
        escalatedTask.setStatus(TaskStatus.PENDING.getCode());
        escalatedTask.setParentTaskId(task.getId());
        escalatedTask.setTimeoutTime(calculateTimeoutTime());
        escalatedTask.setIsTimeout(false);
        taskMapper.insert(escalatedTask);

        // 4. 审计日志
        WfInstance instance = instanceMapper.selectById(task.getInstanceId());
        if (instance != null) {
            saveAuditLog(instance.getId(), instance.getTemplateId(), instance.getTemplateVersionId(),
                    task.getApproverId(), ActionType.TIMEOUT.getCode(),
                    "任务超时，升级给上级: " + superiorId);
        }

        log.info("超时任务升级成功: taskId={}, 原审批人={}, 升级审批人={}",
                task.getId(), task.getApproverId(), superiorId);
    }

    /**
     * 流转到下一节点
     */
    private void moveToNextNode(WfInstance instance, String currentNodeId) {
        WfTemplateVersion version = versionMapper.selectById(instance.getTemplateVersionId());
        try {
            JsonNode processDef = objectMapper.readTree(version.getProcessDefinition());

            // 构建表单数据
            Map<String, Object> formData = buildFormDataMapFromInstance(instance.getId());

            // 获取下一节点
            JsonNode nextNode = getNextNode(processDef, currentNodeId, formData);

            if (nextNode == null || "END".equals(nextNode.get("type").asText())) {
                // 流程结束
                completeInstance(instance);
            } else {
                // 创建下一节点任务
                createTasksForNode(instance, nextNode, instance.getInitiatorId(),
                        instance.getInitiatorDeptId(), formData);
            }
        } catch (Exception e) {
            log.error("流转到下一节点失败", e);
            throw new BusinessException("流程流转失败: " + e.getMessage());
        }
    }

    /**
     * 为节点创建任务
     */
    private void createTasksForNode(WfInstance instance, JsonNode node,
                                     Long initiatorId, Long initiatorDeptId,
                                     Map<String, Object> formData) {
        String nodeId = node.get("id").asText();
        String nodeName = node.get("name").asText();
        String approvalType = node.has("approvalType") ? node.get("approvalType").asText() : "OR_SIGN";

        // 解析审批人
        JsonNode approverConfig = node.get("approver");
        String approverType = approverConfig.get("type").asText();
        String approverValue = approverConfig.get("value").asText();

        List<Long> approverIds = approverResolver.resolve(approverType, approverValue,
                initiatorId, initiatorDeptId, formData);

        if (approverIds.isEmpty()) {
            log.warn("节点 {} 无审批人，自动跳过", nodeId);
            moveToNextNode(instance, nodeId);
            return;
        }

        // 更新实例当前节点
        instance.setCurrentNodeId(nodeId);
        instance.setCurrentNodeName(nodeName);
        instanceMapper.updateById(instance);

        // 创建任务
        for (Long approverId : approverIds) {
            WfTask task = new WfTask();
            task.setInstanceId(instance.getId());
            task.setNodeId(nodeId);
            task.setNodeName(nodeName);
            task.setTaskType("APPROVAL");
            task.setApproverId(approverId);
            task.setApproverType(approverType);
            task.setStatus(TaskStatus.PENDING.getCode());
            task.setTimeoutTime(calculateTimeoutTime());
            task.setIsTimeout(false);

            if ("COUNTERSIGN".equals(approvalType)) {
                task.setCountersignTotal(approverIds.size());
                task.setCountersignApproved(0);
            }

            taskMapper.insert(task);
        }

        log.info("创建任务: node={}, approvers={}, type={}", nodeName, approverIds, approvalType);
    }

    /**
     * 获取下一节点（根据条件分支）
     */
    private JsonNode getNextNode(JsonNode processDef, String currentNodeId, Map<String, Object> formData) {
        JsonNode nodes = processDef.get("nodes");
        JsonNode edges = processDef.get("edges");

        // 查找当前节点的出边
        List<JsonNode> outEdges = new ArrayList<>();
        for (JsonNode edge : edges) {
            if (edge.get("source").asText().equals(currentNodeId)) {
                outEdges.add(edge);
            }
        }

        if (outEdges.isEmpty()) {
            return null; // 结束节点
        }

        // 按优先级排序
        outEdges.sort((a, b) -> {
            int pa = a.has("priority") ? a.get("priority").asInt() : 999;
            int pb = b.has("priority") ? b.get("priority").asInt() : 999;
            return Integer.compare(pa, pb);
        });

        // 评估条件
        for (JsonNode edge : outEdges) {
            String condition = edge.has("condition") ? edge.get("condition").asText() : null;
            if (conditionEvaluator.evaluate(condition, formData)) {
                String targetNodeId = edge.get("target").asText();
                // 查找目标节点
                for (JsonNode node : nodes) {
                    if (node.get("id").asText().equals(targetNodeId)) {
                        return node;
                    }
                }
            }
        }

        return null;
    }

    /**
     * 完成流程实例
     */
    private void completeInstance(WfInstance instance) {
        instance.setStatus(InstanceStatus.COMPLETED.getCode());
        instance.setFinishTime(LocalDateTime.now());
        instance.setCurrentNodeId(null);
        instance.setCurrentNodeName(null);
        // 用LambdaUpdateWrapper显式设置null字段（updateById会跳过null值）
        instanceMapper.update(instance,
                new LambdaUpdateWrapper<WfInstance>()
                        .eq(WfInstance::getId, instance.getId())
                        .set(WfInstance::getCurrentNodeId, null)
                        .set(WfInstance::getCurrentNodeName, null));

        // 清除缓存
        try {
            redisTemplate.delete("workflow:instance:" + instance.getId());
        } catch (Exception e) {
            log.warn("清除实例缓存失败（Redis不可用）: instanceId={}", instance.getId());
        }

        log.info("流程完成: instanceId={}", instance.getId());
    }

    // ========== 辅助方法 ==========

    private JsonNode findStartNode(JsonNode processDef) {
        for (JsonNode node : processDef.get("nodes")) {
            if ("START".equals(node.get("type").asText())) {
                return node;
            }
        }
        return null;
    }

    private String generateInstanceNo(String templateCode) {
        String date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        String random = String.format("%04d", new Random().nextInt(10000));
        return templateCode + "-" + date + "-" + random;
    }

    private Map<String, Object> buildFormDataMap(List<WfFormData> formDataList) {
        Map<String, Object> map = new HashMap<>();
        if (formDataList != null) {
            for (WfFormData fd : formDataList) {
                map.put(fd.getFieldCode(), fd.getFieldValue());
            }
        }
        return map;
    }

    private Map<String, Object> buildFormDataMapFromInstance(Long instanceId) {
        List<WfFormData> formDataList = formDataMapper.selectList(
                new LambdaQueryWrapper<WfFormData>()
                        .eq(WfFormData::getInstanceId, instanceId)
        );
        return buildFormDataMap(formDataList);
    }

    private void saveComment(Long instanceId, Long taskId, String nodeId, String nodeName,
                              Long operatorId, String actionType, String content, String targetNodeId) {
        WfApprovalComment comment = new WfApprovalComment();
        comment.setInstanceId(instanceId);
        comment.setTaskId(taskId);
        comment.setNodeId(nodeId);
        comment.setNodeName(nodeName);
        comment.setOperatorId(operatorId);
        comment.setActionType(actionType);
        comment.setContent(content);
        comment.setTargetNodeId(targetNodeId);
        commentMapper.insert(comment);
    }

    private void saveAuditLog(Long instanceId, Long templateId, Long templateVersionId,
                               Long operatorId, String operationType, String operationDesc) {
        WfAuditLog auditLog = new WfAuditLog();
        auditLog.setInstanceId(instanceId);
        auditLog.setTemplateId(templateId);
        auditLog.setTemplateVersionId(templateVersionId);
        auditLog.setOperatorId(operatorId);
        auditLog.setOperationType(operationType);
        auditLog.setOperationDesc(operationDesc);
        auditLogMapper.insert(auditLog);
    }

    private void cacheInstance(WfInstance instance) {
        try {
            String key = "workflow:instance:" + instance.getId();
            redisTemplate.opsForValue().set(key, instance, 24, TimeUnit.HOURS);
        } catch (Exception e) {
            log.warn("缓存实例信息失败（Redis不可用）: instanceId={}", instance.getId());
        }
    }

    private LocalDateTime calculateTimeoutTime() {
        return LocalDateTime.now().plusHours(48); // 默认48小时超时
    }

    private void cancelPendingTasks(Long instanceId, String nodeId) {
        LambdaQueryWrapper<WfTask> wrapper = new LambdaQueryWrapper<WfTask>()
                .eq(WfTask::getInstanceId, instanceId)
                .eq(WfTask::getStatus, TaskStatus.PENDING.getCode());
        if (nodeId != null) {
            wrapper.eq(WfTask::getNodeId, nodeId);
        }

        List<WfTask> pendingTasks = taskMapper.selectList(wrapper);
        for (WfTask task : pendingTasks) {
            task.setStatus(TaskStatus.CANCELLED.getCode());
            task.setHandleTime(LocalDateTime.now());
            taskMapper.updateById(task);
        }
    }

    private String getNodeApprovalType(WfInstance instance, String nodeId) {
        try {
            WfTemplateVersion version = versionMapper.selectById(instance.getTemplateVersionId());
            JsonNode processDef = objectMapper.readTree(version.getProcessDefinition());
            for (JsonNode node : processDef.get("nodes")) {
                if (node.get("id").asText().equals(nodeId)) {
                    return node.has("approvalType") ? node.get("approvalType").asText() : "OR_SIGN";
                }
            }
        } catch (Exception e) {
            log.error("获取节点审批类型失败", e);
        }
        return "OR_SIGN";
    }

    /**
     * 获取上一节点ID（基于冻结流程定义的图遍历）
     */
    private String getPreviousNodeId(WfInstance instance, String currentNodeId) {
        try {
            WfTemplateVersion version = versionMapper.selectById(instance.getTemplateVersionId());
            JsonNode processDef = objectMapper.readTree(version.getProcessDefinition());
            JsonNode edges = processDef.get("edges");
            JsonNode nodes = processDef.get("nodes");

            // 查找 target == currentNodeId 的边，返回其 source
            for (JsonNode edge : edges) {
                if (edge.get("target").asText().equals(currentNodeId)) {
                    String sourceId = edge.get("source").asText();
                    // 跳过START节点
                    for (JsonNode node : nodes) {
                        if (node.get("id").asText().equals(sourceId)) {
                            if (!"START".equals(node.get("type").asText())) {
                                return sourceId;
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.error("获取上一节点失败", e);
        }
        return null;
    }

    /**
     * 为驳回目标节点重新创建任务（从冻结版本读取节点定义）
     */
    private void createTasksForPreviousNode(WfInstance instance, String nodeId) {
        try {
            WfTemplateVersion version = versionMapper.selectById(instance.getTemplateVersionId());
            JsonNode processDef = objectMapper.readTree(version.getProcessDefinition());
            JsonNode nodes = processDef.get("nodes");

            // 在冻结流程定义中查找目标节点
            JsonNode targetNode = null;
            for (JsonNode node : nodes) {
                if (node.get("id").asText().equals(nodeId)) {
                    targetNode = node;
                    break;
                }
            }

            if (targetNode == null) {
                log.error("驳回目标节点不存在于流程定义中: nodeId={}", nodeId);
                throw new BusinessException("驳回目标节点不存在");
            }

            Map<String, Object> formData = buildFormDataMapFromInstance(instance.getId());
            createTasksForNode(instance, targetNode, instance.getInitiatorId(),
                    instance.getInitiatorDeptId(), formData);

            log.info("驳回到节点成功: nodeId={}, instanceId={}", nodeId, instance.getId());
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("创建驳回节点任务失败", e);
            throw new BusinessException("创建驳回节点任务失败: " + e.getMessage());
        }
    }
}
