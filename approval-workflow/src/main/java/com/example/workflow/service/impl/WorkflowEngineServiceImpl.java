package com.example.workflow.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.workflow.domain.entity.*;
import com.example.workflow.dto.request.ApproveRequest;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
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

    @Value("${workflow.timeout.default-hours:48}")
    private long defaultTimeoutHours;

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

        // 3. 创建流程实例（冻结模板版本和表单配置快照）
        WfInstance instance = new WfInstance();
        instance.setTemplateId(template.getId());
        instance.setTemplateVersionId(version.getId());
        instance.setInstanceNo(generateInstanceNo(template.getTemplateCode()));
        instance.setTitle(request.getTitle());
        instance.setInitiatorId(request.getInitiatorId());
        instance.setInitiatorDeptId(request.getInitiatorDeptId());
        instance.setStatus(InstanceStatus.RUNNING.getCode());
        // 冻结表单字段定义快照，确保后续模板修改不影响此实例的字段校验和回显
        instance.setFormDataSnapshot(version.getFormConfig());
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
            default -> throw new BusinessException("不支持的操作类型: " + actionType);
        }
    }

    /**
     * 撤回后重新提交
     * 使用当前已发布的模板版本创建新实例（不复用旧的冻结版本）
     * 旧实例的表单数据会被复制到新实例中
     */
    @Transactional(rollbackFor = Exception.class)
    public Long resubmit(Long cancelledInstanceId) {
        log.info("重新提交: cancelledInstanceId={}", cancelledInstanceId);

        WfInstance oldInstance = instanceMapper.selectById(cancelledInstanceId);
        if (oldInstance == null) {
            throw new BusinessException("流程实例不存在");
        }
        if (!InstanceStatus.CANCELLED.getCode().equals(oldInstance.getStatus())) {
            throw new BusinessException("只有已取消的实例可以重新提交");
        }

        // 获取当前已发布的模板版本（可能已是新版本）
        WfTemplate template = templateMapper.selectById(oldInstance.getTemplateId());
        if (template == null || !TemplateStatus.PUBLISHED.getCode().equals(template.getStatus())) {
            throw new BusinessException("模板不存在或未发布");
        }

        WfTemplateVersion version = versionMapper.selectOne(
                new LambdaQueryWrapper<WfTemplateVersion>()
                        .eq(WfTemplateVersion::getTemplateId, template.getId())
                        .eq(WfTemplateVersion::getVersion, template.getCurrentVersion())
                        .eq(WfTemplateVersion::getStatus, "PUBLISHED")
        );
        if (version == null) {
            throw new BusinessException("模板版本不存在");
        }

        // 创建新实例，冻结当前已发布版本
        WfInstance newInstance = new WfInstance();
        newInstance.setTemplateId(template.getId());
        newInstance.setTemplateVersionId(version.getId());
        newInstance.setInstanceNo(generateInstanceNo(template.getTemplateCode()));
        newInstance.setTitle(oldInstance.getTitle());
        newInstance.setInitiatorId(oldInstance.getInitiatorId());
        newInstance.setInitiatorDeptId(oldInstance.getInitiatorDeptId());
        newInstance.setStatus(InstanceStatus.RUNNING.getCode());
        newInstance.setFormDataSnapshot(version.getFormConfig());
        instanceMapper.insert(newInstance);

        // 复制旧实例的表单数据到新实例
        List<WfFormData> oldFormDataList = formDataMapper.selectList(
                new LambdaQueryWrapper<WfFormData>()
                        .eq(WfFormData::getInstanceId, cancelledInstanceId)
        );
        for (WfFormData oldFd : oldFormDataList) {
            WfFormData newFd = new WfFormData();
            newFd.setInstanceId(newInstance.getId());
            newFd.setFieldCode(oldFd.getFieldCode());
            newFd.setFieldName(oldFd.getFieldName());
            newFd.setFieldType(oldFd.getFieldType());
            newFd.setFieldValue(oldFd.getFieldValue());
            formDataMapper.insert(newFd);
        }

        // 使用冻结版本的流程定义创建任务
        try {
            JsonNode processDef = objectMapper.readTree(version.getProcessDefinition());
            JsonNode startNode = findStartNode(processDef);
            Map<String, Object> formData = buildFormDataMapFromInstance(newInstance.getId());

            JsonNode firstApprovalNode = getNextNode(processDef, startNode.get("id").asText(), formData);
            if (firstApprovalNode != null && !"END".equals(firstApprovalNode.get("type").asText())) {
                createTasksForNode(newInstance, firstApprovalNode, newInstance.getInitiatorId(),
                        newInstance.getInitiatorDeptId(), formData);
            } else {
                completeInstance(newInstance);
            }
        } catch (Exception e) {
            log.error("解析流程定义失败", e);
            throw new BusinessException("流程定义格式错误: " + e.getMessage());
        }

        saveAuditLog(newInstance.getId(), template.getId(), version.getId(),
                oldInstance.getInitiatorId(), ActionType.SUBMIT.getCode(),
                "重新提交（原实例: " + oldInstance.getInstanceNo() + "）");

        cacheInstance(newInstance);

        log.info("重新提交成功: newInstanceId={}, instanceNo={}",
                newInstance.getId(), newInstance.getInstanceNo());
        return newInstance.getId();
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

        // 处理会签逻辑
        if ("COUNTERSIGN".equals(getNodeApprovalType(instance, task.getNodeId()))) {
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
        }

        // 流转到下一节点
        moveToNextNode(instance, task.getNodeId());

        saveAuditLog(instance.getId(), instance.getTemplateId(), instance.getTemplateVersionId(),
                request.getApproverId(), ActionType.APPROVE.getCode(), "审批通过: " + task.getNodeName());
    }

    /**
     * 处理驳回
     * 驳回到指定节点时，必须验证该节点存在于冻结版本的流程定义中，
     * 并根据冻结版本的节点配置重新创建任务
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

        // 从冻结版本获取流程定义
        JsonNode processDef;
        try {
            WfTemplateVersion version = versionMapper.selectById(instance.getTemplateVersionId());
            processDef = objectMapper.readTree(version.getProcessDefinition());
        } catch (Exception e) {
            log.error("读取冻结版本流程定义失败", e);
            throw new BusinessException("流程定义读取失败: " + e.getMessage());
        }

        // 确定目标节点
        String targetNodeId = request.getTargetNodeId();
        JsonNode targetNode = null;

        if (targetNodeId != null && !targetNodeId.isEmpty()) {
            // 验证目标节点存在于冻结版本中（防止路由到新版本才有的节点）
            targetNode = findNodeById(processDef, targetNodeId);
            if (targetNode == null) {
                throw new BusinessException("目标节点在当前流程版本中不存在: " + targetNodeId);
            }
        } else {
            // 未指定目标节点，查找上一个已审批节点
            String previousNodeId = getPreviousNodeId(instance, task.getNodeId());
            if (previousNodeId != null) {
                targetNodeId = previousNodeId;
                targetNode = findNodeById(processDef, targetNodeId);
            }
        }

        if (targetNode != null && targetNodeId != null) {
            // 回退到目标节点：使用冻结版本的节点定义创建任务
            instance.setCurrentNodeId(targetNodeId);
            instance.setCurrentNodeName(targetNode.get("name").asText());
            instanceMapper.updateById(instance);

            Map<String, Object> formData = buildFormDataMapFromInstance(instance.getId());
            createTasksForNode(instance, targetNode, instance.getInitiatorId(),
                    instance.getInitiatorDeptId(), formData);
        } else {
            // 无可回退节点，终止流程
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
            String condition = null;
            if (edge.has("condition") && !edge.get("condition").isNull()) {
                condition = edge.get("condition").asText();
            }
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
        instanceMapper.updateById(instance);

        // 清除缓存
        try {
            redisTemplate.delete("workflow:instance:" + instance.getId());
        } catch (Exception e) {
            log.warn("清除实例缓存失败，忽略: instanceId={}", instance.getId(), e);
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
            log.warn("缓存实例失败，忽略: instanceId={}", instance.getId(), e);
        }
    }

    private LocalDateTime calculateTimeoutTime() {
        return LocalDateTime.now().plusHours(defaultTimeoutHours);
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

    private String getPreviousNodeId(WfInstance instance, String currentNodeId) {
        // 简化实现：返回上一个已完成的节点
        // 实际应该从流程定义中获取
        List<WfTask> completedTasks = taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getInstanceId, instance.getId())
                        .eq(WfTask::getStatus, TaskStatus.APPROVED.getCode())
                        .orderByDesc(WfTask::getHandleTime)
                        .last("LIMIT 1")
        );
        return completedTasks.isEmpty() ? null : completedTasks.get(0).getNodeId();
    }

    /**
     * 在流程定义中查找指定ID的节点
     */
    private JsonNode findNodeById(JsonNode processDef, String nodeId) {
        JsonNode nodes = processDef.get("nodes");
        if (nodes != null) {
            for (JsonNode node : nodes) {
                if (node.get("id").asText().equals(nodeId)) {
                    return node;
                }
            }
        }
        return null;
    }
}
