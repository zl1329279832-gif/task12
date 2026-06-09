package com.example.workflow;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.workflow.domain.entity.*;
import com.example.workflow.dto.request.ApproveRequest;
import com.example.workflow.dto.request.ResubmitRequest;
import com.example.workflow.dto.request.SaveTemplateRequest;
import com.example.workflow.dto.request.StartProcessRequest;
import com.example.workflow.dto.response.InstanceDetail;
import com.example.workflow.enums.ActionType;
import com.example.workflow.enums.InstanceStatus;
import com.example.workflow.enums.TaskStatus;
import com.example.workflow.exception.BusinessException;
import com.example.workflow.mapper.*;
import com.example.workflow.service.impl.TemplateServiceImpl;
import com.example.workflow.service.impl.WorkflowEngineServiceImpl;
import com.example.workflow.service.impl.WorkflowQueryServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 版本隔离和新功能集成测试
 * 验证模板版本冻结、历史实例回放、撤回重提、加签、超时升级等场景
 */
@SpringBootTest
@ActiveProfiles("test")
class VersionIsolationAndFeaturesTest {

    @Autowired
    private WorkflowEngineServiceImpl workflowEngine;

    @Autowired
    private WorkflowQueryServiceImpl workflowQuery;

    @Autowired
    private TemplateServiceImpl templateService;

    @Autowired
    private WfInstanceMapper instanceMapper;

    @Autowired
    private WfTaskMapper taskMapper;

    @Autowired
    private WfFormDataMapper formDataMapper;

    @Autowired
    private WfAuditLogMapper auditLogMapper;

    @Autowired
    private WfTemplateVersionMapper versionMapper;

    // ========== 常用流程定义 ==========

    private static final String SIMPLE_FLOW = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SUPERIOR", "value": ""}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end", "priority": 1}
                ]
            }
            """;

    private static final String CONDITIONAL_FLOW = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SUPERIOR", "value": ""}},
                    {"id": "finance", "name": "财务审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "ROLE", "value": "FINANCE_MANAGER"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "finance",
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GT\\",\\"value\\":\\"5000\\"}",
                     "priority": 1},
                    {"source": "manager", "target": "end", "priority": 2},
                    {"source": "finance", "target": "end", "priority": 1}
                ]
            }
            """;

    // ========== BUG 修复验证 ==========

    @Test
    @DisplayName("BUG修复-表单数据快照在发起时正确填充")
    void testFormDataSnapshotPopulated() {
        String code = uniqueCode("SNAPSHOT");
        createAndPublishTemplate(code, SIMPLE_FLOW, "{}");

        Long instanceId = startProcess(code, 1L, 2L, amountFormData("3000"));

        WfInstance instance = instanceMapper.selectById(instanceId);
        assertNotNull(instance.getFormDataSnapshot(), "formDataSnapshot不应为空");
        assertTrue(instance.getFormDataSnapshot().contains("3000"), "快照应包含表单值");
        assertTrue(instance.getFormDataSnapshot().contains("amount"), "快照应包含字段编码");
    }

    @Test
    @DisplayName("BUG修复-查询详情返回冻结版本的formConfig而非最新版本")
    void testInstanceDetailReturnsFrozenFormConfig() {
        String code = uniqueCode("FROZEN_FC");
        String formConfigV1 = "{\"fields\":[{\"code\":\"amount\",\"label\":\"采购金额V1\",\"required\":true}]}";
        Long templateId = createAndPublishTemplate(code, SIMPLE_FLOW, formConfigV1);

        // 发起流程（使用V1）
        Long instanceId = startProcess(code, 1L, 2L, amountFormData("3000"));

        // 发布V2（字段定义完全不同）
        String formConfigV2 = "{\"fields\":[{\"code\":\"amount\",\"label\":\"采购金额V2\"},{\"code\":\"reason\",\"label\":\"原因V2\"}]}";
        publishNewVersion(templateId, SIMPLE_FLOW, formConfigV2);

        // 查询实例详情 — 应返回V1的formConfig
        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        assertNotNull(detail.getFormConfig(), "冻结formConfig不应为空");
        assertTrue(detail.getFormConfig().contains("采购金额V1"), "应返回V1的字段标签");
        assertFalse(detail.getFormConfig().contains("采购金额V2"), "不应返回V2的字段标签");
        assertFalse(detail.getFormConfig().contains("原因V2"), "不应返回V2的新增字段");

        assertNotNull(detail.getProcessDefinition(), "冻结processDefinition不应为空");
        assertNotNull(detail.getFormDataSnapshot(), "formDataSnapshot不应为空");
        assertEquals(1, detail.getTemplateVersion(), "应为版本1");
    }

    @Test
    @DisplayName("BUG修复-审计日志包含模板版本ID")
    void testAuditLogContainsVersionId() {
        String code = uniqueCode("AUDIT_VER");
        createAndPublishTemplate(code, SIMPLE_FLOW, "{}");

        Long instanceId = startProcess(code, 1L, 2L, amountFormData("3000"));

        WfInstance instance = instanceMapper.selectById(instanceId);
        Long expectedVersionId = instance.getTemplateVersionId();

        // 查询审计日志
        List<WfAuditLog> logs = auditLogMapper.selectList(
                new LambdaQueryWrapper<WfAuditLog>()
                        .eq(WfAuditLog::getInstanceId, instanceId)
        );

        assertFalse(logs.isEmpty(), "应有审计日志记录");
        for (WfAuditLog log : logs) {
            assertNotNull(log.getTemplateVersionId(), "审计日志应包含模板版本ID");
            assertEquals(expectedVersionId, log.getTemplateVersionId(), "版本ID应与实例冻结版本一致");
        }
    }

    @Test
    @DisplayName("BUG修复-驳回到指定节点正确创建任务")
    void testRejectToNodeCreatesTasks() {
        String code = uniqueCode("REJECT_NODE");
        createAndPublishTemplate(code, CONDITIONAL_FLOW, "{}");

        // 发起流程（金额>5000走财务）
        Long instanceId = startProcess(code, 1L, 2L, amountFormData("8000"));

        // 主管审批通过
        WfTask managerTask = getPendingTask(instanceId, "manager");
        approveTask(managerTask.getId(), 2L);

        // 验证流转到财务节点
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals("finance", instance.getCurrentNodeId());

        // 财务驳回到主管节点
        WfTask financeTask = getPendingTask(instanceId, "finance");
        ApproveRequest rejectRequest = new ApproveRequest();
        rejectRequest.setTaskId(financeTask.getId());
        rejectRequest.setApproverId(5L);
        rejectRequest.setActionType(ActionType.REJECT.getCode());
        rejectRequest.setComment("金额需要调整");
        rejectRequest.setTargetNodeId("manager");
        workflowEngine.approve(rejectRequest);

        // 验证回退到主管节点
        instance = instanceMapper.selectById(instanceId);
        assertEquals("manager", instance.getCurrentNodeId());

        // 验证主管节点有新的PENDING任务
        WfTask newManagerTask = getPendingTask(instanceId, "manager");
        assertNotNull(newManagerTask, "主管节点应有新的待办任务");
        assertEquals(2L, newManagerTask.getApproverId(), "审批人应为张三的上级李四");
    }

    @Test
    @DisplayName("BUG修复-驳回时用图遍历获取上一节点而非启发式")
    void testRejectUsesGraphTraversal() {
        String code = uniqueCode("REJECT_GRAPH");
        createAndPublishTemplate(code, CONDITIONAL_FLOW, "{}");

        Long instanceId = startProcess(code, 1L, 2L, amountFormData("8000"));

        // 主管通过 -> 财务
        WfTask managerTask = getPendingTask(instanceId, "manager");
        approveTask(managerTask.getId(), 2L);

        // 财务驳回（不指定targetNodeId，应通过图遍历找到manager）
        WfTask financeTask = getPendingTask(instanceId, "finance");
        ApproveRequest rejectRequest = new ApproveRequest();
        rejectRequest.setTaskId(financeTask.getId());
        rejectRequest.setApproverId(5L);
        rejectRequest.setActionType(ActionType.REJECT.getCode());
        rejectRequest.setComment("驳回");
        workflowEngine.approve(rejectRequest);

        // 验证回退到manager而非终止
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals("manager", instance.getCurrentNodeId(), "应通过图遍历找到上一节点manager");
        assertEquals(InstanceStatus.RUNNING.getCode(), instance.getStatus(), "流程应继续运行");
    }

    // ========== 撤回重提 ==========

    @Test
    @DisplayName("撤回重提-使用冻结版本重新启动流程")
    void testResubmitAfterWithdraw() {
        String code = uniqueCode("RESUBMIT");
        createAndPublishTemplate(code, SIMPLE_FLOW, "{}");

        // 发起并撤回
        Long instanceId = startProcess(code, 1L, 2L, amountFormData("3000"));
        WfInstance instance = instanceMapper.selectById(instanceId);
        Long frozenVersionId = instance.getTemplateVersionId();

        WfTask task = getPendingTask(instanceId, "manager");
        withdrawProcess(task.getId(), 1L);

        instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.CANCELLED.getCode(), instance.getStatus());

        // 重新提交
        ResubmitRequest resubmitRequest = new ResubmitRequest();
        resubmitRequest.setInstanceId(instanceId);
        resubmitRequest.setInitiatorId(1L);
        workflowEngine.resubmitProcess(resubmitRequest);

        // 验证
        instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.RUNNING.getCode(), instance.getStatus(), "流程应恢复运行");
        assertEquals(frozenVersionId, instance.getTemplateVersionId(), "冻结版本不应改变");
        assertNull(instance.getFinishTime(), "完成时间应清空");

        // 验证有新的待办任务
        WfTask newTask = getPendingTask(instanceId, "manager");
        assertNotNull(newTask, "应创建新的待办任务");

        // 审批通过，验证流程完成
        approveTask(newTask.getId(), 2L);
        instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.COMPLETED.getCode(), instance.getStatus());
    }

    @Test
    @DisplayName("撤回重提-更新表单数据后使用冻结版本的条件路由")
    void testResubmitWithUpdatedFormData() {
        String code = uniqueCode("RESUBMIT_DATA");
        createAndPublishTemplate(code, CONDITIONAL_FLOW, "{}");

        // 发起（金额3000，不走财务）并撤回
        Long instanceId = startProcess(code, 1L, 2L, amountFormData("3000"));
        WfInstance instance = instanceMapper.selectById(instanceId);
        Long frozenVersionId = instance.getTemplateVersionId();

        WfTask task = getPendingTask(instanceId, "manager");
        withdrawProcess(task.getId(), 1L);

        // 重新提交，修改金额为8000（应走财务）
        ResubmitRequest resubmitRequest = new ResubmitRequest();
        resubmitRequest.setInstanceId(instanceId);
        resubmitRequest.setInitiatorId(1L);
        resubmitRequest.setFormDataList(amountFormData("8000"));
        workflowEngine.resubmitProcess(resubmitRequest);

        // 验证版本不变
        instance = instanceMapper.selectById(instanceId);
        assertEquals(frozenVersionId, instance.getTemplateVersionId(), "版本不应改变");

        // 验证表单数据已更新
        List<WfFormData> formData = formDataMapper.selectList(
                new LambdaQueryWrapper<WfFormData>().eq(WfFormData::getInstanceId, instanceId));
        assertEquals(1, formData.size());
        assertEquals("8000", formData.get(0).getFieldValue(), "表单数据应更新为8000");

        // 验证快照更新
        instance = instanceMapper.selectById(instanceId);
        assertTrue(instance.getFormDataSnapshot().contains("8000"), "快照应更新");

        // 主管通过 -> 应走到财务节点（因为金额>5000）
        WfTask managerTask = getPendingTask(instanceId, "manager");
        approveTask(managerTask.getId(), 2L);

        instance = instanceMapper.selectById(instanceId);
        assertEquals("finance", instance.getCurrentNodeId(), "金额>5000应走到财务节点");
    }

    @Test
    @DisplayName("撤回重提-非发起人重提应失败")
    void testResubmitByNonInitiatorFails() {
        String code = uniqueCode("RESUBMIT_PERM");
        createAndPublishTemplate(code, SIMPLE_FLOW, "{}");

        Long instanceId = startProcess(code, 1L, 2L, amountFormData("3000"));
        WfTask task = getPendingTask(instanceId, "manager");
        withdrawProcess(task.getId(), 1L);

        // 非发起人尝试重提
        ResubmitRequest resubmitRequest = new ResubmitRequest();
        resubmitRequest.setInstanceId(instanceId);
        resubmitRequest.setInitiatorId(2L); // 不是发起人
        BusinessException ex = assertThrows(BusinessException.class,
                () -> workflowEngine.resubmitProcess(resubmitRequest));
        assertEquals("只有发起人可以重新提交", ex.getMessage());
    }

    @Test
    @DisplayName("撤回重提-非撤回状态重提应失败")
    void testResubmitNonCancelledFails() {
        String code = uniqueCode("RESUBMIT_STATUS");
        createAndPublishTemplate(code, SIMPLE_FLOW, "{}");

        Long instanceId = startProcess(code, 1L, 2L, amountFormData("3000"));

        // 流程还在运行，尝试重提
        ResubmitRequest resubmitRequest = new ResubmitRequest();
        resubmitRequest.setInstanceId(instanceId);
        resubmitRequest.setInitiatorId(1L);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> workflowEngine.resubmitProcess(resubmitRequest));
        assertEquals("只有已撤回的流程可以重新提交", ex.getMessage());
    }

    // ========== 加签 ==========

    @Test
    @DisplayName("加签-加签后需所有人完成才流转")
    void testAddSign() {
        String code = uniqueCode("ADD_SIGN");
        createAndPublishTemplate(code, SIMPLE_FLOW, "{}");

        Long instanceId = startProcess(code, 1L, 2L, amountFormData("3000"));

        // 李四(2)是主管审批人，加签给王五(3)
        WfTask managerTask = getPendingTask(instanceId, "manager");
        ApproveRequest addSignRequest = new ApproveRequest();
        addSignRequest.setTaskId(managerTask.getId());
        addSignRequest.setApproverId(2L);
        addSignRequest.setActionType(ActionType.ADD_SIGN.getCode());
        addSignRequest.setAddSignUserIds(Arrays.asList(3L));
        addSignRequest.setComment("请王五协助审核");
        workflowEngine.approve(addSignRequest);

        // 验证加签任务已创建
        List<WfTask> pendingTasks = taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getInstanceId, instanceId)
                        .eq(WfTask::getNodeId, "manager")
                        .eq(WfTask::getStatus, TaskStatus.PENDING.getCode())
        );
        assertEquals(2, pendingTasks.size(), "应有2个待办任务（原审批人+加签人）");

        // 李四先通过
        approveTask(managerTask.getId(), 2L);

        // 流程不应流转（王五还没审批）
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals("manager", instance.getCurrentNodeId(), "加签人未审批，不应流转");
        assertEquals(InstanceStatus.RUNNING.getCode(), instance.getStatus());

        // 王五通过加签任务
        WfTask addSignTask = getPendingTask(instanceId, "manager");
        assertNotNull(addSignTask);
        assertEquals(3L, addSignTask.getApproverId());
        approveTask(addSignTask.getId(), 3L);

        // 流程应完成
        instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.COMPLETED.getCode(), instance.getStatus(), "所有人审批完成后应流转");
    }

    @Test
    @DisplayName("加签-加签人员列表为空应失败")
    void testAddSignEmptyListFails() {
        String code = uniqueCode("ADD_SIGN_EMPTY");
        createAndPublishTemplate(code, SIMPLE_FLOW, "{}");

        Long instanceId = startProcess(code, 1L, 2L, amountFormData("3000"));
        WfTask task = getPendingTask(instanceId, "manager");

        ApproveRequest addSignRequest = new ApproveRequest();
        addSignRequest.setTaskId(task.getId());
        addSignRequest.setApproverId(2L);
        addSignRequest.setActionType(ActionType.ADD_SIGN.getCode());
        addSignRequest.setAddSignUserIds(Collections.emptyList());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> workflowEngine.approve(addSignRequest));
        assertEquals("加签人员列表不能为空", ex.getMessage());
    }

    // ========== 转交版本隔离 ==========

    @Test
    @DisplayName("转交后继续审批-使用冻结版本完成流转")
    void testDelegatedTaskUsesFrozenVersion() {
        String code = uniqueCode("DELEGATE_VER");
        Long templateId = createAndPublishTemplate(code, SIMPLE_FLOW, "{\"fields\":[{\"code\":\"amount\",\"label\":\"金额V1\"}]}");

        Long instanceId = startProcess(code, 1L, 2L, amountFormData("3000"));
        WfInstance instance = instanceMapper.selectById(instanceId);
        Long frozenVersionId = instance.getTemplateVersionId();

        // 发布V2（完全不同的流程）
        String flowV2 = """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "director", "name": "总监审批V2", "type": "APPROVAL", "approvalType": "OR_SIGN",
                         "approver": {"type": "ROLE", "value": "DIRECTOR"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "director"},
                        {"source": "director", "target": "end", "priority": 1}
                    ]
                }
                """;
        publishNewVersion(templateId, flowV2, "{\"fields\":[{\"code\":\"amount\",\"label\":\"金额V2\"}]}");

        // 主管转交给王五
        WfTask managerTask = getPendingTask(instanceId, "manager");
        ApproveRequest delegateRequest = new ApproveRequest();
        delegateRequest.setTaskId(managerTask.getId());
        delegateRequest.setApproverId(2L);
        delegateRequest.setActionType(ActionType.DELEGATE.getCode());
        delegateRequest.setDelegateToUserId(3L);
        delegateRequest.setComment("转交给王五");
        workflowEngine.approve(delegateRequest);

        // 王五审批通过（应使用V1的流程定义，走end节点）
        WfTask delegatedTask = getPendingTask(instanceId, "manager");
        assertEquals(3L, delegatedTask.getApproverId());
        approveTask(delegatedTask.getId(), 3L);

        // 验证流程按V1完成
        instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.COMPLETED.getCode(), instance.getStatus(), "应按冻结版本V1完成");
        assertEquals(frozenVersionId, instance.getTemplateVersionId(), "版本ID不应改变");

        // 查询详情验证返回V1配置
        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        assertTrue(detail.getFormConfig().contains("金额V1"), "应返回V1的formConfig");
    }

    // ========== 超时升级 ==========

    @Test
    @DisplayName("超时升级-超时任务自动升级给上级审批人")
    void testTimeoutEscalation() {
        // 使用SPECIFIED指定赵六(4)为审批人，赵六的上级是孙七(5)
        String flowWithSpecified = """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "reviewer", "name": "审核", "type": "APPROVAL", "approvalType": "OR_SIGN",
                         "approver": {"type": "SPECIFIED", "value": "4"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "reviewer"},
                        {"source": "reviewer", "target": "end", "priority": 1}
                    ]
                }
                """;
        String code = uniqueCode("TIMEOUT");
        createAndPublishTemplate(code, flowWithSpecified, "{}");

        Long instanceId = startProcess(code, 1L, 2L, amountFormData("3000"));

        // 手动将任务超时时间设为过去
        WfTask task = getPendingTask(instanceId, "reviewer");
        assertNotNull(task);
        assertEquals(4L, task.getApproverId());
        task.setTimeoutTime(LocalDateTime.now().minusHours(1));
        taskMapper.updateById(task);

        // 触发超时检查
        workflowEngine.checkTimeoutTasks();

        // 验证原任务被标记为超时并取消
        WfTask updatedTask = taskMapper.selectById(task.getId());
        assertEquals(TaskStatus.CANCELLED.getCode(), updatedTask.getStatus(), "原任务应被取消");
        assertTrue(updatedTask.getIsTimeout(), "应标记为超时");

        // 验证创建了升级任务给孙七(5)
        WfTask escalatedTask = getPendingTask(instanceId, "reviewer");
        assertNotNull(escalatedTask, "应创建升级任务");
        assertEquals(5L, escalatedTask.getApproverId(), "升级任务应分配给赵六的上级孙七");
        assertEquals(task.getId(), escalatedTask.getParentTaskId(), "父任务应指向原任务");
    }

    // ========== 历史实例回放 ==========

    @Test
    @DisplayName("历史实例回放-已完成实例在模板更新后仍返回冻结数据")
    void testHistoryInstanceReplay() {
        String code = uniqueCode("REPLAY");
        String formConfigV1 = "{\"fields\":[{\"code\":\"amount\",\"label\":\"采购金额\",\"type\":\"AMOUNT\",\"required\":true}]}";
        Long templateId = createAndPublishTemplate(code, SIMPLE_FLOW, formConfigV1);

        // 发起并完成流程
        Long instanceId = startProcess(code, 1L, 2L, amountFormData("5000"));
        WfTask task = getPendingTask(instanceId, "manager");
        approveTask(task.getId(), 2L);

        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.COMPLETED.getCode(), instance.getStatus());
        Long frozenVersionId = instance.getTemplateVersionId();

        // 发布V2（完全不同的表单和流程）
        String formConfigV2 = "{\"fields\":[{\"code\":\"budget\",\"label\":\"预算V2\"},{\"code\":\"dept\",\"label\":\"部门V2\"}]}";
        String flowV2 = """
                {
                    "nodes": [
                        {"id": "start", "name": "开始", "type": "START"},
                        {"id": "ceo", "name": "CEO审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                         "approver": {"type": "ROLE", "value": "ADMIN"}},
                        {"id": "end", "name": "结束", "type": "END"}
                    ],
                    "edges": [
                        {"source": "start", "target": "ceo"},
                        {"source": "ceo", "target": "end", "priority": 1}
                    ]
                }
                """;
        publishNewVersion(templateId, flowV2, formConfigV2);

        // 回放已完成实例 — 应返回V1的所有冻结数据
        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);

        // 验证冻结的formConfig是V1
        assertNotNull(detail.getFormConfig());
        assertTrue(detail.getFormConfig().contains("采购金额"), "应返回V1的表单字段");
        assertFalse(detail.getFormConfig().contains("预算V2"), "不应包含V2的字段");

        // 验证冻结的processDefinition是V1
        assertNotNull(detail.getProcessDefinition());
        assertTrue(detail.getProcessDefinition().contains("主管审批"), "应返回V1的节点名称");
        assertFalse(detail.getProcessDefinition().contains("CEO审批"), "不应包含V2的节点名称");

        // 验证表单数据快照
        assertNotNull(detail.getFormDataSnapshot());
        assertTrue(detail.getFormDataSnapshot().contains("5000"), "快照应包含原始提交数据");

        // 验证版本号
        assertEquals(1, detail.getTemplateVersion(), "应为版本1");
        assertEquals(frozenVersionId, instance.getTemplateVersionId());
    }

    // ========== 辅助方法 ==========

    private String uniqueCode(String prefix) {
        return prefix + "_" + System.currentTimeMillis() + "_" + new Random().nextInt(10000);
    }

    private Long createAndPublishTemplate(String code, String processDefinition, String formConfig) {
        SaveTemplateRequest saveRequest = new SaveTemplateRequest();
        saveRequest.setTemplateCode(code);
        saveRequest.setTemplateName("测试模板-" + code);
        saveRequest.setProcessDefinition(processDefinition);
        saveRequest.setFormConfig(formConfig);

        Long templateId = templateService.saveTemplate(saveRequest);
        templateService.publishTemplate(templateId);
        return templateId;
    }

    private void publishNewVersion(Long templateId, String processDefinition, String formConfig) {
        SaveTemplateRequest saveRequest = new SaveTemplateRequest();
        saveRequest.setTemplateId(templateId);
        saveRequest.setTemplateCode("UPDATED");
        saveRequest.setTemplateName("更新版模板");
        saveRequest.setProcessDefinition(processDefinition);
        saveRequest.setFormConfig(formConfig);

        templateService.saveTemplate(saveRequest);
        templateService.publishTemplate(templateId);
    }

    private Long startProcess(String templateCode, Long initiatorId, Long deptId, List<WfFormData> formDataList) {
        StartProcessRequest request = new StartProcessRequest();
        request.setTemplateCode(templateCode);
        request.setTitle("测试流程-" + templateCode);
        request.setInitiatorId(initiatorId);
        request.setInitiatorDeptId(deptId);
        request.setFormDataList(formDataList);
        return workflowEngine.startProcess(request);
    }

    private List<WfFormData> amountFormData(String amount) {
        WfFormData formData = new WfFormData();
        formData.setFieldCode("amount");
        formData.setFieldName("采购金额");
        formData.setFieldType("AMOUNT");
        formData.setFieldValue(amount);
        return Arrays.asList(formData);
    }

    private WfTask getPendingTask(Long instanceId, String nodeId) {
        List<WfTask> tasks = taskMapper.selectList(
                new LambdaQueryWrapper<WfTask>()
                        .eq(WfTask::getInstanceId, instanceId)
                        .eq(WfTask::getNodeId, nodeId)
                        .eq(WfTask::getStatus, TaskStatus.PENDING.getCode())
        );
        return tasks.isEmpty() ? null : tasks.get(0);
    }

    private void approveTask(Long taskId, Long approverId) {
        ApproveRequest request = new ApproveRequest();
        request.setTaskId(taskId);
        request.setApproverId(approverId);
        request.setActionType(ActionType.APPROVE.getCode());
        request.setComment("同意");
        workflowEngine.approve(request);
    }

    private void withdrawProcess(Long taskId, Long initiatorId) {
        ApproveRequest request = new ApproveRequest();
        request.setTaskId(taskId);
        request.setApproverId(initiatorId);
        request.setActionType(ActionType.WITHDRAW.getCode());
        request.setComment("撤回");
        workflowEngine.approve(request);
    }
}
