package com.example.workflow;

import com.example.workflow.domain.entity.WfInstance;
import com.example.workflow.domain.entity.WfTask;
import com.example.workflow.domain.entity.WfTemplate;
import com.example.workflow.domain.entity.WfTemplateVersion;
import com.example.workflow.dto.request.ApproveRequest;
import com.example.workflow.dto.request.StartProcessRequest;
import com.example.workflow.domain.entity.WfFormData;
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

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 流程引擎集成测试
 * 采购申请示例：超过5000走主管和财务，否则只走主管
 */
@SpringBootTest
@ActiveProfiles("test")
class WorkflowEngineTest {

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

    /**
     * 测试1：采购申请 - 金额小于5000，只走主管审批
     */
    @Test
    @DisplayName("采购申请-金额3000-只走主管审批-通过")
    void testPurchaseBelow5000_Approved() {
        // 准备流程定义JSON（采购申请流程）
        String processDefinition = """
            {
                "nodes": [
                    {"id": "start", "name": "开始", "type": "START"},
                    {"id": "manager", "name": "主管审批", "type": "APPROVAL", "approvalType": "OR_SIGN",
                     "approver": {"type": "SUPERIOR", "value": ""}},
                    {"id": "end", "name": "结束", "type": "END"}
                ],
                "edges": [
                    {"source": "start", "target": "manager"},
                    {"source": "manager", "target": "end", "condition": null, "priority": 1}
                ]
            }
            """;

        // 创建并发布模板
        String templateCode = "PURCHASE_TEST_1_" + System.currentTimeMillis();
        Long templateId = createAndPublishTemplateWithCode(templateCode, processDefinition);

        // 发起流程
        StartProcessRequest request = new StartProcessRequest();
        request.setTemplateCode(templateCode);
        request.setTitle("采购申请-笔记本电脑-3000元");
        request.setInitiatorId(1L); // 张三
        request.setInitiatorDeptId(2L); // 技术部

        WfFormData amountField = new WfFormData();
        amountField.setFieldCode("amount");
        amountField.setFieldName("采购金额");
        amountField.setFieldType("AMOUNT");
        amountField.setFieldValue("3000");

        request.setFormDataList(Arrays.asList(amountField));

        Long instanceId = workflowEngine.startProcess(request);
        assertNotNull(instanceId);

        // 验证实例状态
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.RUNNING.getCode(), instance.getStatus());
        assertEquals("manager", instance.getCurrentNodeId());

        // 查询待办任务
        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        assertEquals(1, detail.getPendingTasks().size());

        WfTask managerTask = detail.getPendingTasks().get(0);
        assertEquals("manager", managerTask.getNodeId());
        assertEquals(2L, managerTask.getApproverId()); // 李四（张三的上级）

        // 主管审批通过
        ApproveRequest approveRequest = new ApproveRequest();
        approveRequest.setTaskId(managerTask.getId());
        approveRequest.setApproverId(2L);
        approveRequest.setActionType(ActionType.APPROVE.getCode());
        approveRequest.setComment("同意采购");

        workflowEngine.approve(approveRequest);

        // 验证流程完成
        instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.COMPLETED.getCode(), instance.getStatus());
        assertNotNull(instance.getFinishTime());
    }

    /**
     * 测试2：采购申请 - 金额超过5000，走主管+财务审批
     */
    @Test
    @DisplayName("采购申请-金额8000-走主管和财务审批-通过")
    void testPurchaseAbove5000_Approved() {
        // 准备流程定义JSON（带条件分支）
        String processDefinition = """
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

        Long templateId = createAndPublishTemplate(processDefinition);

        // 发起流程
        StartProcessRequest request = new StartProcessRequest();
        WfTemplate template = templateService.getTemplate(templateId);
        request.setTemplateCode(template.getTemplateCode());
        request.setTitle("采购申请-服务器-8000元");
        request.setInitiatorId(1L);
        request.setInitiatorDeptId(2L);

        WfFormData amountField = new WfFormData();
        amountField.setFieldCode("amount");
        amountField.setFieldName("采购金额");
        amountField.setFieldType("AMOUNT");
        amountField.setFieldValue("8000");

        request.setFormDataList(Arrays.asList(amountField));

        Long instanceId = workflowEngine.startProcess(request);

        // 验证流转到主管节点
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals("manager", instance.getCurrentNodeId());

        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask managerTask = detail.getPendingTasks().get(0);

        // 主管审批通过
        ApproveRequest approveRequest = new ApproveRequest();
        approveRequest.setTaskId(managerTask.getId());
        approveRequest.setApproverId(2L);
        approveRequest.setActionType(ActionType.APPROVE.getCode());
        approveRequest.setComment("同意");

        workflowEngine.approve(approveRequest);

        // 验证流转到财务节点（因为金额>5000）
        instance = instanceMapper.selectById(instanceId);
        assertEquals("finance", instance.getCurrentNodeId());

        detail = workflowQuery.getInstanceDetail(instanceId);
        assertEquals(1, detail.getPendingTasks().size());
        WfTask financeTask = detail.getPendingTasks().get(0);
        assertEquals("finance", financeTask.getNodeId());
        assertEquals(5L, financeTask.getApproverId()); // 孙七（财务经理）

        // 财务审批通过
        approveRequest.setTaskId(financeTask.getId());
        approveRequest.setApproverId(5L);
        approveRequest.setComment("财务同意");

        workflowEngine.approve(approveRequest);

        // 验证流程完成
        instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.COMPLETED.getCode(), instance.getStatus());
    }

    /**
     * 测试3：驳回流程
     */
    @Test
    @DisplayName("采购申请-主管驳回")
    void testPurchase_Rejected() {
        String processDefinition = """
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

        Long templateId = createAndPublishTemplate(processDefinition);

        StartProcessRequest request = new StartProcessRequest();
        WfTemplate template = templateService.getTemplate(templateId);
        request.setTemplateCode(template.getTemplateCode());
        request.setTitle("采购申请-测试驳回");
        request.setInitiatorId(1L);
        request.setInitiatorDeptId(2L);

        Long instanceId = workflowEngine.startProcess(request);

        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask managerTask = detail.getPendingTasks().get(0);

        // 主管驳回
        ApproveRequest approveRequest = new ApproveRequest();
        approveRequest.setTaskId(managerTask.getId());
        approveRequest.setApproverId(2L);
        approveRequest.setActionType(ActionType.REJECT.getCode());
        approveRequest.setComment("预算不足，驳回");

        workflowEngine.approve(approveRequest);

        // 验证流程终止
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.TERMINATED.getCode(), instance.getStatus());
    }

    /**
     * 测试4：转交任务
     */
    @Test
    @DisplayName("采购申请-主管转交给其他人")
    void testPurchase_Delegated() {
        String processDefinition = """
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

        Long templateId = createAndPublishTemplate(processDefinition);

        StartProcessRequest request = new StartProcessRequest();
        WfTemplate template = templateService.getTemplate(templateId);
        request.setTemplateCode(template.getTemplateCode());
        request.setTitle("采购申请-测试转交");
        request.setInitiatorId(1L);
        request.setInitiatorDeptId(2L);

        Long instanceId = workflowEngine.startProcess(request);

        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask managerTask = detail.getPendingTasks().get(0);

        // 主管转交给王五
        ApproveRequest approveRequest = new ApproveRequest();
        approveRequest.setTaskId(managerTask.getId());
        approveRequest.setApproverId(2L);
        approveRequest.setActionType(ActionType.DELEGATE.getCode());
        approveRequest.setDelegateToUserId(3L); // 王五
        approveRequest.setComment("转交给王五处理");

        workflowEngine.approve(approveRequest);

        // 验证任务已转交
        detail = workflowQuery.getInstanceDetail(instanceId);
        assertEquals(1, detail.getPendingTasks().size());
        WfTask newTask = detail.getPendingTasks().get(0);
        assertEquals(3L, newTask.getApproverId()); // 王五
        assertEquals(managerTask.getId(), newTask.getParentTaskId());
    }

    /**
     * 测试5：撤回流程
     */
    @Test
    @DisplayName("采购申请-发起人撤回")
    void testPurchase_Withdraw() {
        String processDefinition = """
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

        Long templateId = createAndPublishTemplate(processDefinition);

        StartProcessRequest request = new StartProcessRequest();
        WfTemplate template = templateService.getTemplate(templateId);
        request.setTemplateCode(template.getTemplateCode());
        request.setTitle("采购申请-测试撤回");
        request.setInitiatorId(1L);
        request.setInitiatorDeptId(2L);

        Long instanceId = workflowEngine.startProcess(request);

        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask managerTask = detail.getPendingTasks().get(0);

        // 发起人撤回
        ApproveRequest approveRequest = new ApproveRequest();
        approveRequest.setTaskId(managerTask.getId());
        approveRequest.setApproverId(1L); // 发起人张三
        approveRequest.setActionType(ActionType.WITHDRAW.getCode());
        approveRequest.setComment("不需要了，撤回");

        workflowEngine.approve(approveRequest);

        // 验证流程已取消
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.CANCELLED.getCode(), instance.getStatus());
    }

    /**
     * 测试6：异常回滚 - 审批时任务不存在
     */
    @Test
    @DisplayName("异常回滚-任务不存在")
    void testException_TaskNotFound() {
        ApproveRequest request = new ApproveRequest();
        request.setTaskId(99999L);
        request.setApproverId(1L);
        request.setActionType(ActionType.APPROVE.getCode());

        BusinessException exception = assertThrows(BusinessException.class, () -> {
            workflowEngine.approve(request);
        });

        assertEquals("任务不存在", exception.getMessage());
    }

    /**
     * 测试7：异常回滚 - 非发起人撤回
     */
    @Test
    @DisplayName("异常回滚-非发起人撤回")
    void testException_WithdrawByNonInitiator() {
        String processDefinition = """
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

        Long templateId = createAndPublishTemplate(processDefinition);

        StartProcessRequest request = new StartProcessRequest();
        WfTemplate template = templateService.getTemplate(templateId);
        request.setTemplateCode(template.getTemplateCode());
        request.setTitle("采购申请-测试非发起人撤回");
        request.setInitiatorId(1L);
        request.setInitiatorDeptId(2L);

        Long instanceId = workflowEngine.startProcess(request);

        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask managerTask = detail.getPendingTasks().get(0);

        // 非发起人尝试撤回
        ApproveRequest approveRequest = new ApproveRequest();
        approveRequest.setTaskId(managerTask.getId());
        approveRequest.setApproverId(2L); // 李四，不是发起人
        approveRequest.setActionType(ActionType.WITHDRAW.getCode());

        BusinessException exception = assertThrows(BusinessException.class, () -> {
            workflowEngine.approve(approveRequest);
        });

        assertEquals("只有发起人可以撤回", exception.getMessage());

        // 验证流程仍在运行
        WfInstance instance = instanceMapper.selectById(instanceId);
        assertEquals(InstanceStatus.RUNNING.getCode(), instance.getStatus());
    }

    /**
     * 测试8：模板版本冻结
     */
    @Test
    @DisplayName("模板版本冻结-发起后修改模板不影响旧实例")
    void testTemplateVersionFrozen() {
        String processDefinitionV1 = """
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

        Long templateId = createAndPublishTemplate(processDefinitionV1);

        // 发起流程
        StartProcessRequest request = new StartProcessRequest();
        WfTemplate template = templateService.getTemplate(templateId);
        request.setTemplateCode(template.getTemplateCode());
        request.setTitle("采购申请-测试版本冻结");
        request.setInitiatorId(1L);
        request.setInitiatorDeptId(2L);

        Long instanceId = workflowEngine.startProcess(request);

        WfInstance instance = instanceMapper.selectById(instanceId);
        Long frozenVersionId = instance.getTemplateVersionId();

        // 修改并发布新版本
        String processDefinitionV2 = """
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

        createAndPublishTemplateWithId(templateId, processDefinitionV2);

        // 验证实例仍使用冻结的版本
        instance = instanceMapper.selectById(instanceId);
        assertEquals(frozenVersionId, instance.getTemplateVersionId());

        InstanceDetail detail = workflowQuery.getInstanceDetail(instanceId);
        WfTask task = detail.getPendingTasks().get(0);
        assertEquals("manager", task.getNodeId()); // 仍是V1的主管节点
    }

    // ========== 辅助方法 ==========

    private Long createAndPublishTemplate(String processDefinition) {
        String templateCode = "PURCHASE_" + System.currentTimeMillis();
        return createAndPublishTemplateWithCode(templateCode, processDefinition);
    }

    private Long createAndPublishTemplateWithCode(String templateCode, String processDefinition) {
        com.example.workflow.dto.request.SaveTemplateRequest saveRequest =
                new com.example.workflow.dto.request.SaveTemplateRequest();
        saveRequest.setTemplateCode(templateCode);
        saveRequest.setTemplateName("采购申请流程-" + templateCode);
        saveRequest.setProcessDefinition(processDefinition);
        saveRequest.setFormConfig("{}");

        Long templateId = templateService.saveTemplate(saveRequest);
        templateService.publishTemplate(templateId);

        return templateId;
    }

    private Long createAndPublishTemplateWithId(Long templateId, String processDefinition) {
        com.example.workflow.dto.request.SaveTemplateRequest saveRequest =
                new com.example.workflow.dto.request.SaveTemplateRequest();
        saveRequest.setTemplateId(templateId);
        saveRequest.setTemplateCode("PURCHASE_UPDATED");
        saveRequest.setTemplateName("采购申请流程-更新版");
        saveRequest.setProcessDefinition(processDefinition);
        saveRequest.setFormConfig("{}");

        templateService.saveTemplate(saveRequest);
        templateService.publishTemplate(templateId);

        return templateId;
    }
}
