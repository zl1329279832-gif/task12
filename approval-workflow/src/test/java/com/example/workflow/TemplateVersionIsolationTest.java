package com.example.workflow;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.workflow.domain.entity.*;
import com.example.workflow.dto.request.ApproveRequest;
import com.example.workflow.dto.request.SaveTemplateRequest;
import com.example.workflow.dto.request.StartProcessRequest;
import com.example.workflow.dto.response.InstanceDetail;
import com.example.workflow.enums.ActionType;
import com.example.workflow.enums.InstanceStatus;
import com.example.workflow.enums.TaskStatus;
import com.example.workflow.exception.BusinessException;
import com.example.workflow.mapper.WfAuditLogMapper;
import com.example.workflow.mapper.WfInstanceMapper;
import com.example.workflow.mapper.WfTaskMapper;
import com.example.workflow.service.impl.TemplateServiceImpl;
import com.example.workflow.service.impl.WorkflowEngineServiceImpl;
import com.example.workflow.service.impl.WorkflowQueryServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 模板版本隔离与历史实例回放测试
 * 验证实例创建后，模板修改和新版本发布不影响旧实例的流程路由、表单回显和审批行为
 */
@SpringBootTest
@ActiveProfiles("test")
class TemplateVersionIsolationTest {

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
    private WfAuditLogMapper auditLogMapper;

    // ========== 测试1：版本隔离 - 节点流转仍使用冻结版本的路由 ==========

    @Test
    @DisplayName("版本隔离：V1实例在V2发布后仍按V1路由完成审批")
    void testVersionIsolation_NodeTransition() {
        // V1: start -> manager -> end (无财务节点)
        String processDefV1 = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批V1", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SUPERIOR", "value": ""}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end", "priority": 1}
                ]
            }
            """;

        String templateCode = "ISO_NODE_" + System.currentTimeMillis();
        Long templateId = createAndPublishTemplateWithCode(templateCode, processDefV1, "{}");

        // 发起流程（使用V1）
        StartProcessRequest startReq = new StartProcessRequest();
        startReq.setTemplateCode(templateCode);
        startReq.setTitle("版本隔离-节点流转测试");
        startReq.setInitiatorId(1L);
        startReq.setInitiatorDeptId(2L);

        Long instanceId = workflowEngine.startProcess(startReq);
        WfInstance instance = instanceMapper.selectById(instanceId);
        Long frozenVersionId = instance.getTemplateVersionId();

        // 发布V2: start -> director(总监) -> finance(财务) -> end
        String processDefV2 = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "director", "name": "总监审批V2", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "ROLE", "value": "DIRECTOR"}},
                    {"id": "finance", "name": "财务审批V2", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "ROLE", "value": "FINANCE_MANAGER"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "director"},
                    {"source": "director", "target": "finance", "priority": 1},
                    {"source": "finance", "target": "end", "priority": 1}
                ]
            }
            """;
        publishNewVersion(templateId, processDefV2, "{}");

        // 验证：实例仍冻结在V1版本
        instance = instanceMapper.selectById(instanceId);
        assertEquals(frozenVersionId, instance.getTemplateVersionId(), "实例的冻结版本不应改变");
        assertEquals("manager", instance.getCurrentNodeId(), "实例当前节点应为V1的manager");

        // 审批通过 manager 节点
        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        assertEquals(1, detail.getPendingTasks().size());
        WfTask managerTask = detail.getPendingTasks().get(0);
        assertEquals("manager", managerTask.getNodeId());

        ApproveRequest approveReq = new ApproveRequest();
        approveReq.setTaskId(managerTask.getId());
        approveReq.setApproverId(2L);
        approveReq.setActionType(ActionType.APPROVE.getCode());
        approveReq.setComment("同意");
        workflowEngine.approve(approveReq);

        // 验证：V1路由下，manager之后直接到end，流程应完成
        // 而不是进入V2的director或finance节点
        instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.COMPLETED.getCode(), instance.getStatus(),
                "V1实例在manager审批后应直接完成，不应流转到V2的新节点");
    }

    // ========== 测试2：条件路由使用冻结版本的流程定义 ==========

    @Test
    @DisplayName("版本隔离：条件分支使用冻结版本定义，不受V2条件变更影响")
    void testVersionIsolation_ConditionRouting() {
        // V1: amount > 5000 -> finance, else -> end
        String processDefV1 = """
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

        String templateCode = "ISO_COND_" + System.currentTimeMillis();
        Long templateId = createAndPublishTemplateWithCode(templateCode, processDefV1, "{}");

        // 发起流程，金额=8000（V1下应走finance）
        StartProcessRequest startReq = new StartProcessRequest();
        startReq.setTemplateCode(templateCode);
        startReq.setTitle("版本隔离-条件路由测试");
        startReq.setInitiatorId(1L);
        startReq.setInitiatorDeptId(2L);

        WfFormData amountField = new WfFormData();
        amountField.setFieldCode("amount");
        amountField.setFieldName("采购金额");
        amountField.setFieldType("AMOUNT");
        amountField.setFieldValue("8000");
        startReq.setFormDataList(Arrays.asList(amountField));

        Long instanceId = workflowEngine.startProcess(startReq);

        // 发布V2：条件改为 amount > 10000 才走finance（如果V2生效，8000不会走finance）
        String processDefV2 = """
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
                     "condition": "{\\"field\\":\\"amount\\",\\"operator\\":\\"GT\\",\\"value\\":\\"10000\\"}",
                     "priority": 1},
                    {"source": "manager", "target": "end", "priority": 2},
                    {"source": "finance", "target": "end", "priority": 1}
                ]
            }
            """;
        publishNewVersion(templateId, processDefV2, "{}");

        // 审批通过manager
        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask managerTask = detail.getPendingTasks().get(0);

        ApproveRequest approveReq = new ApproveRequest();
        approveReq.setTaskId(managerTask.getId());
        approveReq.setApproverId(2L);
        approveReq.setActionType(ActionType.APPROVE.getCode());
        approveReq.setComment("同意");
        workflowEngine.approve(approveReq);

        // 验证：虽然V2条件为>10000，但V1条件为>5000，8000>5000仍应流转到finance
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals("finance", instance.getCurrentNodeId(),
                "V1实例应使用V1的条件（>5000），金额8000应流转到finance，而非V2的条件（>10000）");
    }

    // ========== 测试3：表单配置隔离 - 查询返回冻结版本的formConfig ==========

    @Test
    @DisplayName("版本隔离：实例详情返回冻结版本的表单配置，而非当前模板配置")
    void testVersionIsolation_FormConfig() {
        String formConfigV1 = """
            {"fields":[{"code":"amount","name":"采购金额","type":"AMOUNT","required":true}]}
            """;
        String processDefV1 = """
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

        String templateCode = "ISO_FORM_" + System.currentTimeMillis();
        Long templateId = createAndPublishTemplateWithCode(templateCode, processDefV1, formConfigV1);

        // 发起流程
        StartProcessRequest startReq = new StartProcessRequest();
        startReq.setTemplateCode(templateCode);
        startReq.setTitle("版本隔离-表单配置测试");
        startReq.setInitiatorId(1L);
        startReq.setInitiatorDeptId(2L);

        WfFormData amountField = new WfFormData();
        amountField.setFieldCode("amount");
        amountField.setFieldName("采购金额");
        amountField.setFieldType("AMOUNT");
        amountField.setFieldValue("3000");
        startReq.setFormDataList(Arrays.asList(amountField));

        Long instanceId = workflowEngine.startProcess(startReq);

        // 发布V2，表单新增字段
        String formConfigV2 = """
            {"fields":[{"code":"amount","name":"采购金额","type":"AMOUNT","required":true},{"code":"reason","name":"采购原因","type":"TEXTAREA","required":true}]}
            """;
        publishNewVersion(templateId, processDefV1, formConfigV2);

        // 查询实例详情
        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);

        // 验证：formConfig应为V1的配置（只有amount字段），不包含V2新增的reason字段
        assertNotNull(detail.getFormConfig(), "实例详情应包含冻结版本的表单配置");
        assertTrue(detail.getFormConfig().contains("amount"), "应包含amount字段");
        assertFalse(detail.getFormConfig().contains("reason"),
                "不应包含V2新增的reason字段，因为实例使用的是V1的冻结表单配置");
    }

    // ========== 测试4：驳回后重新创建任务（使用冻结版本节点定义） ==========

    @Test
    @DisplayName("驳回重审：驳回到上一节点后正确创建任务")
    void testRejectToPreviousNode_CreatesTasks() {
        String processDef = """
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

        String templateCode = "REJECT_NODE_" + System.currentTimeMillis();
        createAndPublishTemplateWithCode(templateCode, processDef, "{}");

        // 发起流程，金额8000，走manager -> finance
        StartProcessRequest startReq = new StartProcessRequest();
        startReq.setTemplateCode(templateCode);
        startReq.setTitle("驳回重审测试");
        startReq.setInitiatorId(1L);
        startReq.setInitiatorDeptId(2L);

        WfFormData amountField = new WfFormData();
        amountField.setFieldCode("amount");
        amountField.setFieldName("采购金额");
        amountField.setFieldType("AMOUNT");
        amountField.setFieldValue("8000");
        startReq.setFormDataList(Arrays.asList(amountField));

        Long instanceId = workflowEngine.startProcess(startReq);

        // 主管审批通过
        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask managerTask = detail.getPendingTasks().get(0);

        ApproveRequest approveReq = new ApproveRequest();
        approveReq.setTaskId(managerTask.getId());
        approveReq.setApproverId(2L);
        approveReq.setActionType(ActionType.APPROVE.getCode());
        approveReq.setComment("同意");
        workflowEngine.approve(approveReq);

        // 验证流转到finance
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals("finance", instance.getCurrentNodeId());

        // 财务驳回（不指定targetNodeId，应自动回退到manager）
        detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask financeTask = detail.getPendingTasks().get(0);

        ApproveRequest rejectReq = new ApproveRequest();
        rejectReq.setTaskId(financeTask.getId());
        rejectReq.setApproverId(5L);
        rejectReq.setActionType(ActionType.REJECT.getCode());
        rejectReq.setComment("金额有误，驳回到主管");
        workflowEngine.approve(rejectReq);

        // 验证：回退到manager节点，并重新创建了manager的待办任务
        instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.RUNNING.getCode(), instance.getStatus(), "实例应仍在运行");
        assertEquals("manager", instance.getCurrentNodeId(), "应回退到manager节点");

        detail = workflowQuery.getInstanceDetail(instanceId);
        assertFalse(detail.getPendingTasks().isEmpty(), "回退后应有新的待办任务");
        assertEquals("manager", detail.getPendingTasks().get(0).getNodeId(),
                "新任务应在manager节点");
    }

    // ========== 测试5：驳回时指定不存在的节点应拒绝 ==========

    @Test
    @DisplayName("驳回验证：指定冻结版本中不存在的节点应抛出异常")
    void testRejectToNonExistentNode_Rejected() {
        // V1: 只有 start, manager, end
        String processDefV1 = """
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

        String templateCode = "REJECT_INV_" + System.currentTimeMillis();
        Long templateId = createAndPublishTemplateWithCode(templateCode, processDefV1, "{}");

        // 发起流程
        StartProcessRequest startReq = new StartProcessRequest();
        startReq.setTemplateCode(templateCode);
        startReq.setTitle("驳回-无效节点测试");
        startReq.setInitiatorId(1L);
        startReq.setInitiatorDeptId(2L);

        Long instanceId = workflowEngine.startProcess(startReq);

        // 发布V2，新增"director"节点
        String processDefV2 = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SUPERIOR", "value": ""}},
                    {"id": "director", "name": "总监审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "ROLE", "value": "DIRECTOR"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "director", "priority": 1},
                    {"source": "director", "target": "end", "priority": 1}
                ]
            }
            """;
        publishNewVersion(templateId, processDefV2, "{}");

        // 尝试驳回到"director"节点（V2才有，V1没有）
        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask managerTask = detail.getPendingTasks().get(0);

        ApproveRequest rejectReq = new ApproveRequest();
        rejectReq.setTaskId(managerTask.getId());
        rejectReq.setApproverId(2L);
        rejectReq.setActionType(ActionType.REJECT.getCode());
        rejectReq.setTargetNodeId("director"); // V1中不存在
        rejectReq.setComment("驳回到总监");

        BusinessException ex = assertThrows(BusinessException.class, () -> {
            workflowEngine.approve(rejectReq);
        });
        assertTrue(ex.getMessage().contains("目标节点在当前流程版本中不存在"),
                "应提示目标节点在冻结版本中不存在");

        // 验证实例仍在运行
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.RUNNING.getCode(), instance.getStatus());
    }

    // ========== 测试6：撤回后重新提交使用最新版本 ==========

    @Test
    @DisplayName("撤回重提：撤回后resubmit使用当前已发布的模板版本")
    void testWithdrawAndResubmit() {
        // V1: start -> manager -> end
        String processDefV1 = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批V1", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SUPERIOR", "value": ""}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end", "priority": 1}
                ]
            }
            """;

        String templateCode = "RESUBMIT_" + System.currentTimeMillis();
        Long templateId = createAndPublishTemplateWithCode(templateCode, processDefV1, "{}");

        // 发起流程
        StartProcessRequest startReq = new StartProcessRequest();
        startReq.setTemplateCode(templateCode);
        startReq.setTitle("撤回重提测试");
        startReq.setInitiatorId(1L);
        startReq.setInitiatorDeptId(2L);

        WfFormData amountField = new WfFormData();
        amountField.setFieldCode("amount");
        amountField.setFieldName("采购金额");
        amountField.setFieldType("AMOUNT");
        amountField.setFieldValue("3000");
        startReq.setFormDataList(Arrays.asList(amountField));

        Long oldInstanceId = workflowEngine.startProcess(startReq);
        WfInstance oldInstance = instanceMapper.selectById(oldInstanceId);
        Long oldVersionId = oldInstance.getTemplateVersionId();

        // 撤回
        InstanceDetail detail = workflowQuery.getInstanceDetail(oldInstanceId);
        WfTask managerTask = detail.getPendingTasks().get(0);

        ApproveRequest withdrawReq = new ApproveRequest();
        withdrawReq.setTaskId(managerTask.getId());
        withdrawReq.setApproverId(1L); // 发起人
        withdrawReq.setActionType(ActionType.WITHDRAW.getCode());
        withdrawReq.setComment("需要修改");
        workflowEngine.approve(withdrawReq);

        // 验证已取消
        oldInstance = instanceMapper.selectById(oldInstanceId);
        assertEquals(InstanceStatus.CANCELLED.getCode(), oldInstance.getStatus());

        // 发布V2: start -> manager -> finance -> end
        String processDefV2 = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批V2", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SUPERIOR", "value": ""}},
                    {"id": "finance", "name": "财务审批V2", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "ROLE", "value": "FINANCE_MANAGER"}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "finance", "priority": 1},
                    {"source": "finance", "target": "end", "priority": 1}
                ]
            }
            """;
        publishNewVersion(templateId, processDefV2, "{}");

        // 重新提交
        Long newInstanceId = workflowEngine.resubmit(oldInstanceId);
        assertNotNull(newInstanceId);
        assertNotEquals(oldInstanceId, newInstanceId, "新实例ID应与旧实例不同");

        WfInstance newInstance = instanceMapper.selectById(newInstanceId);
        assertEquals(InstanceStatus.RUNNING.getCode(), newInstance.getStatus());
        assertNotEquals(oldVersionId, newInstance.getTemplateVersionId(),
                "新实例应使用V2版本，而非旧的V1冻结版本");

        // 验证新实例使用V2路由：manager审批后应流转到finance
        detail = workflowQuery.getInstanceDetail(newInstanceId);
        WfTask newManagerTask = detail.getPendingTasks().get(0);
        assertEquals("manager", newManagerTask.getNodeId());

        ApproveRequest approveReq = new ApproveRequest();
        approveReq.setTaskId(newManagerTask.getId());
        approveReq.setApproverId(2L);
        approveReq.setActionType(ActionType.APPROVE.getCode());
        approveReq.setComment("同意");
        workflowEngine.approve(approveReq);

        // V2: manager之后是finance
        newInstance = instanceMapper.selectById(newInstanceId);
        assertEquals("finance", newInstance.getCurrentNodeId(),
                "新实例在V2下，manager审批后应流转到finance");
    }

    // ========== 测试7：转交后继续审批仍使用冻结版本 ==========

    @Test
    @DisplayName("转交隔离：转交后的新任务仍属于冻结版本的节点")
    void testDelegation_VersionIsolation() {
        String processDefV1 = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批V1", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SUPERIOR", "value": ""}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end", "priority": 1}
                ]
            }
            """;

        String templateCode = "DELEG_ISO_" + System.currentTimeMillis();
        Long templateId = createAndPublishTemplateWithCode(templateCode, processDefV1, "{}");

        StartProcessRequest startReq = new StartProcessRequest();
        startReq.setTemplateCode(templateCode);
        startReq.setTitle("转交版本隔离测试");
        startReq.setInitiatorId(1L);
        startReq.setInitiatorDeptId(2L);

        Long instanceId = workflowEngine.startProcess(startReq);

        // 转交给王五
        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask managerTask = detail.getPendingTasks().get(0);

        ApproveRequest delegateReq = new ApproveRequest();
        delegateReq.setTaskId(managerTask.getId());
        delegateReq.setApproverId(2L);
        delegateReq.setActionType(ActionType.DELEGATE.getCode());
        delegateReq.setDelegateToUserId(3L); // 王五
        delegateReq.setComment("转交");
        workflowEngine.approve(delegateReq);

        // 发布V2（完全不同的节点结构）
        String processDefV2 = """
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
        publishNewVersion(templateId, processDefV2, "{}");

        // 王五审批转交后的任务
        detail = workflowQuery.getInstanceDetail(instanceId);
        assertEquals(1, detail.getPendingTasks().size());
        WfTask delegatedTask = detail.getPendingTasks().get(0);
        assertEquals(3L, delegatedTask.getApproverId());
        assertEquals("manager", delegatedTask.getNodeId(),
                "转交后的任务仍应在V1的manager节点");

        // 王五审批通过
        ApproveRequest approveReq = new ApproveRequest();
        approveReq.setTaskId(delegatedTask.getId());
        approveReq.setApproverId(3L);
        approveReq.setActionType(ActionType.APPROVE.getCode());
        approveReq.setComment("同意");
        workflowEngine.approve(approveReq);

        // V1路由：manager之后是end，流程应完成
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.COMPLETED.getCode(), instance.getStatus(),
                "转交后审批通过，V1路由下应直接完成");
    }

    // ========== 测试8：审计日志记录冻结版本ID ==========

    @Test
    @DisplayName("审计日志：每条操作记录都包含冻结的模板版本ID")
    void testAuditLog_RecordsTemplateVersionId() {
        String processDef = """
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

        String templateCode = "AUDIT_VER_" + System.currentTimeMillis();
        createAndPublishTemplateWithCode(templateCode, processDef, "{}");

        StartProcessRequest startReq = new StartProcessRequest();
        startReq.setTemplateCode(templateCode);
        startReq.setTitle("审计日志版本测试");
        startReq.setInitiatorId(1L);
        startReq.setInitiatorDeptId(2L);

        Long instanceId = workflowEngine.startProcess(startReq);
        WfInstance instance = instanceMapper.selectById(instanceId);

        // 验证SUBMIT审计日志包含版本ID
        List<WfAuditLog> submitLogs = auditLogMapper.selectList(
                new LambdaQueryWrapper<WfAuditLog>()
                        .eq(WfAuditLog::getInstanceId, instanceId)
                        .eq(WfAuditLog::getOperationType, "SUBMIT")
        );
        assertFalse(submitLogs.isEmpty(), "应有SUBMIT审计日志");
        assertEquals(instance.getTemplateVersionId(), submitLogs.get(0).getTemplateVersionId(),
                "SUBMIT审计日志应包含冻结版本ID");

        // 审批通过
        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask managerTask = detail.getPendingTasks().get(0);

        ApproveRequest approveReq = new ApproveRequest();
        approveReq.setTaskId(managerTask.getId());
        approveReq.setApproverId(2L);
        approveReq.setActionType(ActionType.APPROVE.getCode());
        approveReq.setComment("同意");
        workflowEngine.approve(approveReq);

        // 验证APPROVE审计日志包含版本ID
        List<WfAuditLog> approveLogs = auditLogMapper.selectList(
                new LambdaQueryWrapper<WfAuditLog>()
                        .eq(WfAuditLog::getInstanceId, instanceId)
                        .eq(WfAuditLog::getOperationType, "APPROVE")
        );
        assertFalse(approveLogs.isEmpty(), "应有APPROVE审计日志");
        assertEquals(instance.getTemplateVersionId(), approveLogs.get(0).getTemplateVersionId(),
                "APPROVE审计日志应包含冻结版本ID");
    }

    // ========== 测试9：字符串数值的条件路由（模拟从DB读取的表单数据） ==========

    @Test
    @DisplayName("条件评估：表单数据为字符串数值时正确进行数字比较")
    void testConditionEvaluation_StringNumericValues() {
        // 使用 amount > 5000 的条件，表单值存储为字符串"10000"
        // 字符串比较 "10000" < "5000"（字典序），但数值比较 10000 > 5000
        String processDef = """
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

        String templateCode = "STR_NUM_" + System.currentTimeMillis();
        createAndPublishTemplateWithCode(templateCode, processDef, "{}");

        // 金额=10000，存储为字符串。
        // 如果按字符串比较："10000" < "5000"（字典序），不会走finance
        // 如果按数值比较：10000 > 5000，会走finance
        StartProcessRequest startReq = new StartProcessRequest();
        startReq.setTemplateCode(templateCode);
        startReq.setTitle("字符串数值条件测试");
        startReq.setInitiatorId(1L);
        startReq.setInitiatorDeptId(2L);

        WfFormData amountField = new WfFormData();
        amountField.setFieldCode("amount");
        amountField.setFieldName("采购金额");
        amountField.setFieldType("AMOUNT");
        amountField.setFieldValue("10000"); // 字符串"10000"
        startReq.setFormDataList(Arrays.asList(amountField));

        Long instanceId = workflowEngine.startProcess(startReq);

        // 主管审批通过
        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask managerTask = detail.getPendingTasks().get(0);

        ApproveRequest approveReq = new ApproveRequest();
        approveReq.setTaskId(managerTask.getId());
        approveReq.setApproverId(2L);
        approveReq.setActionType(ActionType.APPROVE.getCode());
        approveReq.setComment("同意");
        workflowEngine.approve(approveReq);

        // 验证：10000 > 5000 为真，应流转到finance
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals("finance", instance.getCurrentNodeId(),
                "金额10000应正确识别为大于5000（数值比较），流转到finance节点");
    }

    // ========== 测试10：formDataSnapshot在实例创建时被冻结 ==========

    @Test
    @DisplayName("表单快照：实例创建时formDataSnapshot被正确填充")
    void testFormDataSnapshot_PopulatedOnCreate() {
        String formConfig = """
            {"fields":[{"code":"amount","name":"采购金额","type":"AMOUNT","required":true},{"code":"dept","name":"部门","type":"SELECT","required":true}]}
            """;
        String processDef = """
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

        String templateCode = "SNAPSHOT_" + System.currentTimeMillis();
        createAndPublishTemplateWithCode(templateCode, processDef, formConfig);

        StartProcessRequest startReq = new StartProcessRequest();
        startReq.setTemplateCode(templateCode);
        startReq.setTitle("表单快照测试");
        startReq.setInitiatorId(1L);
        startReq.setInitiatorDeptId(2L);

        Long instanceId = workflowEngine.startProcess(startReq);

        WfInstance instance = instanceMapper.selectById(instanceId);
        assertNotNull(instance.getFormDataSnapshot(), "formDataSnapshot应在实例创建时被填充");
        assertTrue(instance.getFormDataSnapshot().contains("amount"),
                "快照应包含amount字段定义");
        assertTrue(instance.getFormDataSnapshot().contains("dept"),
                "快照应包含dept字段定义");
    }

    // ========== 测试11：resubmit对非取消实例应拒绝 ==========

    @Test
    @DisplayName("resubmit异常：非CANCELLED状态的实例不允许重新提交")
    void testResubmit_NonCancelledInstance_Rejected() {
        String processDef = """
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

        String templateCode = "RESUBMIT_ERR_" + System.currentTimeMillis();
        createAndPublishTemplateWithCode(templateCode, processDef, "{}");

        StartProcessRequest startReq = new StartProcessRequest();
        startReq.setTemplateCode(templateCode);
        startReq.setTitle("resubmit异常测试");
        startReq.setInitiatorId(1L);
        startReq.setInitiatorDeptId(2L);

        Long instanceId = workflowEngine.startProcess(startReq);

        // RUNNING状态的实例不允许resubmit
        BusinessException ex = assertThrows(BusinessException.class, () -> {
            workflowEngine.resubmit(instanceId);
        });
        assertTrue(ex.getMessage().contains("只有已取消的实例可以重新提交"));
    }

    // ========== 辅助方法 ==========

    private Long createAndPublishTemplateWithCode(String templateCode, String processDefinition, String formConfig) {
        SaveTemplateRequest saveRequest = new SaveTemplateRequest();
        saveRequest.setTemplateCode(templateCode);
        saveRequest.setTemplateName("测试流程-" + templateCode);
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
        saveRequest.setTemplateName("更新版");
        saveRequest.setProcessDefinition(processDefinition);
        saveRequest.setFormConfig(formConfig);

        templateService.saveTemplate(saveRequest);
        templateService.publishTemplate(templateId);
    }
}
