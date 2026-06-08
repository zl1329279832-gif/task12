package com.approval;

import com.approval.config.BizException;
import com.approval.dto.*;
import com.approval.entity.ProcessInstance;
import com.approval.entity.WfTask;
import com.approval.service.ProcessEngineService;
import com.approval.service.TemplateService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Import(TestConfig.class)
@Transactional
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PurchaseApprovalTest {

    @Autowired
    private TemplateService templateService;

    @Autowired
    private ProcessEngineService engineService;

    private static final Long MANAGER_ID = 100L;
    private static final Long FINANCE_ID = 200L;
    private static final Long INITIATOR_ID = 1L;

    /**
     * 配置采购申请流程模板:
     * START → CONDITION(金额判断) →
     *   金额 <= 5000 → manager_low(主管审批) → END
     *   金额 > 5000  → manager_high(主管审批) → finance(财务审批) → END
     */
    private void setupPurchaseTemplate() {
        // 1. 创建模板
        TemplateCreateDTO tmpl = new TemplateCreateDTO();
        tmpl.setTemplateKey("PURCHASE");
        tmpl.setName("采购申请");
        tmpl.setCategory("PURCHASE");
        tmpl.setDescription("采购申请流程");
        var template = templateService.createTemplate(tmpl);
        Long tid = template.getId();

        // 2. 添加表单字段
        addField(tid, "title", "采购标题", "TEXT", 1);
        addField(tid, "amount", "采购金额", "NUMBER", 1);
        addField(tid, "reason", "采购原因", "TEXTAREA", 0);

        // 3. 添加节点
        // START节点
        NodeDefinitionDTO start = new NodeDefinitionDTO();
        start.setNodeKey("start");
        start.setNodeName("开始");
        start.setNodeType("START");
        start.setNextNodeKey("amount_check");
        start.setSortOrder(0);
        templateService.addNodeDefinition(tid, start);

        // 条件节点：金额判断
        NodeDefinitionDTO condition = new NodeDefinitionDTO();
        condition.setNodeKey("amount_check");
        condition.setNodeName("金额判断");
        condition.setNodeType("CONDITION");
        condition.setNextNodeKey("manager_low"); // 默认走低金额
        condition.setSortOrder(1);

        ConditionRuleDTO highRule = new ConditionRuleDTO();
        highRule.setRuleName("高金额走主管+财务");
        highRule.setFieldKey("amount");
        highRule.setOperator("GT");
        highRule.setValue("5000");
        highRule.setTargetNodeKey("manager_high");
        highRule.setPriority(0);

        ConditionRuleDTO lowRule = new ConditionRuleDTO();
        lowRule.setRuleName("低金额只走主管");
        lowRule.setFieldKey("amount");
        lowRule.setOperator("LTE");
        lowRule.setValue("5000");
        lowRule.setTargetNodeKey("manager_low");
        lowRule.setPriority(1);

        condition.setConditions(List.of(highRule, lowRule));
        templateService.addNodeDefinition(tid, condition);

        // 主管审批（低金额）
        NodeDefinitionDTO managerLow = new NodeDefinitionDTO();
        managerLow.setNodeKey("manager_low");
        managerLow.setNodeName("主管审批");
        managerLow.setNodeType("APPROVAL");
        managerLow.setApproveType("SEQUENTIAL");
        managerLow.setAssigneeType("SPECIFIED_USER");
        managerLow.setAssigneeValue(String.valueOf(MANAGER_ID));
        managerLow.setNextNodeKey("end");
        managerLow.setSortOrder(2);
        templateService.addNodeDefinition(tid, managerLow);

        // 主管审批（高金额）
        NodeDefinitionDTO managerHigh = new NodeDefinitionDTO();
        managerHigh.setNodeKey("manager_high");
        managerHigh.setNodeName("主管审批");
        managerHigh.setNodeType("APPROVAL");
        managerHigh.setApproveType("SEQUENTIAL");
        managerHigh.setAssigneeType("SPECIFIED_USER");
        managerHigh.setAssigneeValue(String.valueOf(MANAGER_ID));
        managerHigh.setNextNodeKey("finance");
        managerHigh.setSortOrder(3);
        templateService.addNodeDefinition(tid, managerHigh);

        // 财务审批
        NodeDefinitionDTO finance = new NodeDefinitionDTO();
        finance.setNodeKey("finance");
        finance.setNodeName("财务审批");
        finance.setNodeType("APPROVAL");
        finance.setApproveType("SEQUENTIAL");
        finance.setAssigneeType("SPECIFIED_USER");
        finance.setAssigneeValue(String.valueOf(FINANCE_ID));
        finance.setTimeoutHours(24);
        finance.setNextNodeKey("end");
        finance.setSortOrder(4);
        templateService.addNodeDefinition(tid, finance);

        // END节点
        NodeDefinitionDTO end = new NodeDefinitionDTO();
        end.setNodeKey("end");
        end.setNodeName("结束");
        end.setNodeType("END");
        end.setSortOrder(5);
        templateService.addNodeDefinition(tid, end);

        // 4. 发布版本
        templateService.publishVersion(tid, 999L);
    }

    private void addField(Long tid, String key, String name, String type, int required) {
        FormFieldDTO f = new FormFieldDTO();
        f.setFieldKey(key);
        f.setFieldName(name);
        f.setFieldType(type);
        f.setRequired(required);
        templateService.addFormField(tid, f);
    }

    private ProcessStartDTO buildStartDTO(double amount) {
        ProcessStartDTO dto = new ProcessStartDTO();
        dto.setTemplateKey("PURCHASE");
        dto.setTitle("采购申请-测试");
        dto.setInitiatorId(INITIATOR_ID);
        dto.setInitiatorName("张三");
        dto.setDeptId(10L);
        Map<String, Object> form = new HashMap<>();
        form.put("title", "办公用品采购");
        form.put("amount", amount);
        form.put("reason", "部门需要");
        dto.setFormData(form);
        return dto;
    }

    // ========== 流程状态测试 ==========

    @Test
    @Order(1)
    @DisplayName("金额3000: 只走主管审批，主管通过即完成")
    void testLowAmountApproval() {
        setupPurchaseTemplate();

        ProcessInstance instance = engineService.startProcess(buildStartDTO(3000));
        assertNotNull(instance.getId());
        assertEquals("RUNNING", instance.getStatus());

        // 应该在 manager_low 节点
        List<WfTask> tasks = engineService.getTasksByInstance(instance.getId());
        assertEquals(1, tasks.size());
        assertEquals("manager_low", tasks.get(0).getNodeKey());
        assertEquals(MANAGER_ID, tasks.get(0).getAssigneeId());
        assertEquals("PENDING", tasks.get(0).getStatus());

        // 主管审批通过
        ApprovalDTO approval = new ApprovalDTO();
        approval.setTaskId(tasks.get(0).getId());
        approval.setOperatorId(MANAGER_ID);
        approval.setOperatorName("李主管");
        approval.setComment("同意采购");
        engineService.approve(approval);

        // 流程应该已完成
        ProcessInstance finished = engineService.getInstance(instance.getId());
        assertEquals("APPROVED", finished.getStatus());
        assertNotNull(finished.getFinishedAt());
    }

    @Test
    @Order(2)
    @DisplayName("金额8000: 走主管+财务审批，两个都通过才完成")
    void testHighAmountApproval() {
        setupPurchaseTemplate();

        ProcessInstance instance = engineService.startProcess(buildStartDTO(8000));
        assertEquals("RUNNING", instance.getStatus());

        // 应该在 manager_high 节点
        List<WfTask> tasks = engineService.getTasksByInstance(instance.getId());
        assertEquals(1, tasks.size());
        assertEquals("manager_high", tasks.get(0).getNodeKey());

        // 主管审批通过
        ApprovalDTO mgr = new ApprovalDTO();
        mgr.setTaskId(tasks.get(0).getId());
        mgr.setOperatorId(MANAGER_ID);
        mgr.setOperatorName("李主管");
        mgr.setComment("主管同意");
        engineService.approve(mgr);

        // 流程应该流转到财务节点
        ProcessInstance running = engineService.getInstance(instance.getId());
        assertEquals("RUNNING", running.getStatus());
        assertEquals("finance", running.getCurrentNodeKey());

        // 获取财务任务
        List<WfTask> allTasks = engineService.getTasksByInstance(instance.getId());
        WfTask financeTask = allTasks.stream()
                .filter(t -> "finance".equals(t.getNodeKey()) && "PENDING".equals(t.getStatus()))
                .findFirst().orElseThrow();
        assertEquals(FINANCE_ID, financeTask.getAssigneeId());
        assertNotNull(financeTask.getDeadline()); // 有超时设置

        // 财务审批通过
        ApprovalDTO fin = new ApprovalDTO();
        fin.setTaskId(financeTask.getId());
        fin.setOperatorId(FINANCE_ID);
        fin.setOperatorName("王财务");
        fin.setComment("财务同意");
        engineService.approve(fin);

        // 流程完成
        ProcessInstance finished = engineService.getInstance(instance.getId());
        assertEquals("APPROVED", finished.getStatus());
    }

    @Test
    @Order(3)
    @DisplayName("金额5000: 边界值测试，走主管审批")
    void testBoundaryAmount() {
        setupPurchaseTemplate();

        ProcessInstance instance = engineService.startProcess(buildStartDTO(5000));
        List<WfTask> tasks = engineService.getTasksByInstance(instance.getId());
        assertEquals(1, tasks.size());
        assertEquals("manager_low", tasks.get(0).getNodeKey());
    }

    // ========== 驳回测试 ==========

    @Test
    @Order(4)
    @DisplayName("驳回终止流程")
    void testReject() {
        setupPurchaseTemplate();

        ProcessInstance instance = engineService.startProcess(buildStartDTO(3000));
        List<WfTask> tasks = engineService.getTasksByInstance(instance.getId());

        ApprovalDTO rejection = new ApprovalDTO();
        rejection.setTaskId(tasks.get(0).getId());
        rejection.setOperatorId(MANAGER_ID);
        rejection.setOperatorName("李主管");
        rejection.setComment("预算不足，驳回");
        engineService.reject(rejection);

        ProcessInstance rejected = engineService.getInstance(instance.getId());
        assertEquals("REJECTED", rejected.getStatus());
        assertNotNull(rejected.getFinishedAt());
    }

    @Test
    @Order(5)
    @DisplayName("驳回到指定节点（财务驳回到主管节点重审）")
    void testRejectToNode() {
        setupPurchaseTemplate();

        ProcessInstance instance = engineService.startProcess(buildStartDTO(8000));
        List<WfTask> tasks = engineService.getTasksByInstance(instance.getId());

        // 主管先通过
        ApprovalDTO mgr = new ApprovalDTO();
        mgr.setTaskId(tasks.get(0).getId());
        mgr.setOperatorId(MANAGER_ID);
        mgr.setOperatorName("李主管");
        mgr.setComment("主管同意");
        engineService.approve(mgr);

        // 财务驳回到主管节点
        List<WfTask> allTasks = engineService.getTasksByInstance(instance.getId());
        WfTask financeTask = allTasks.stream()
                .filter(t -> "finance".equals(t.getNodeKey()) && "PENDING".equals(t.getStatus()))
                .findFirst().orElseThrow();

        ApprovalDTO reject = new ApprovalDTO();
        reject.setTaskId(financeTask.getId());
        reject.setOperatorId(FINANCE_ID);
        reject.setOperatorName("王财务");
        reject.setComment("发票信息有误，请重新确认");
        reject.setTargetNodeKey("manager_high");
        engineService.reject(reject);

        // 流程仍在运行，回到主管节点
        ProcessInstance running = engineService.getInstance(instance.getId());
        assertEquals("RUNNING", running.getStatus());
        assertEquals("manager_high", running.getCurrentNodeKey());

        // 主管重新有一个待办任务
        List<WfTask> pendingTasks = engineService.getPendingTasks(MANAGER_ID);
        assertFalse(pendingTasks.isEmpty());
    }

    // ========== 撤回测试 ==========

    @Test
    @Order(6)
    @DisplayName("发起人撤回流程")
    void testWithdraw() {
        setupPurchaseTemplate();

        ProcessInstance instance = engineService.startProcess(buildStartDTO(3000));
        assertEquals("RUNNING", instance.getStatus());

        engineService.withdraw(instance.getId(), INITIATOR_ID, "张三");

        ProcessInstance cancelled = engineService.getInstance(instance.getId());
        assertEquals("CANCELLED", cancelled.getStatus());

        // 所有任务应被取消
        List<WfTask> tasks = engineService.getTasksByInstance(instance.getId());
        for (WfTask t : tasks) {
            assertEquals("CANCELLED", t.getStatus());
        }
    }

    // ========== 转交测试 ==========

    @Test
    @Order(7)
    @DisplayName("审批任务转交")
    void testTransfer() {
        setupPurchaseTemplate();

        ProcessInstance instance = engineService.startProcess(buildStartDTO(3000));
        List<WfTask> tasks = engineService.getTasksByInstance(instance.getId());
        WfTask originalTask = tasks.get(0);

        // 主管转交给副主管 (ID=101)
        ApprovalDTO transfer = new ApprovalDTO();
        transfer.setTaskId(originalTask.getId());
        transfer.setOperatorId(MANAGER_ID);
        transfer.setOperatorName("李主管");
        transfer.setComment("出差中，转交副主管处理");
        transfer.setTransferToUserId(101L);
        transfer.setTransferToUserName("赵副主管");
        engineService.transfer(transfer);

        // 原任务变为已转交
        List<WfTask> allTasks = engineService.getTasksByInstance(instance.getId());
        WfTask transferred = allTasks.stream()
                .filter(t -> t.getId().equals(originalTask.getId()))
                .findFirst().orElseThrow();
        assertEquals("TRANSFERRED", transferred.getStatus());

        // 副主管有新的待办任务
        WfTask newTask = allTasks.stream()
                .filter(t -> "PENDING".equals(t.getStatus()))
                .findFirst().orElseThrow();
        assertEquals(101L, newTask.getAssigneeId());
        assertEquals(MANAGER_ID, newTask.getTransferredFrom());
    }

    // ========== 异常回滚测试 ==========

    @Test
    @Order(8)
    @DisplayName("非审批人操作抛出异常")
    void testUnauthorizedApproval() {
        setupPurchaseTemplate();

        ProcessInstance instance = engineService.startProcess(buildStartDTO(3000));
        List<WfTask> tasks = engineService.getTasksByInstance(instance.getId());

        ApprovalDTO dto = new ApprovalDTO();
        dto.setTaskId(tasks.get(0).getId());
        dto.setOperatorId(999L); // 非审批人
        dto.setOperatorName("无关人员");
        dto.setComment("尝试越权审批");

        BizException ex = assertThrows(BizException.class, () -> engineService.approve(dto));
        assertEquals("无权操作此任务", ex.getMessage());

        // 任务状态不变
        List<WfTask> unchanged = engineService.getTasksByInstance(instance.getId());
        assertEquals("PENDING", unchanged.get(0).getStatus());
    }

    @Test
    @Order(9)
    @DisplayName("重复审批抛出异常")
    void testDuplicateApproval() {
        setupPurchaseTemplate();

        ProcessInstance instance = engineService.startProcess(buildStartDTO(3000));
        List<WfTask> tasks = engineService.getTasksByInstance(instance.getId());

        ApprovalDTO dto = new ApprovalDTO();
        dto.setTaskId(tasks.get(0).getId());
        dto.setOperatorId(MANAGER_ID);
        dto.setOperatorName("李主管");
        dto.setComment("同意");
        engineService.approve(dto);

        // 重复审批
        BizException ex = assertThrows(BizException.class, () -> engineService.approve(dto));
        assertEquals("任务已处理", ex.getMessage());
    }

    @Test
    @Order(10)
    @DisplayName("非发起人无法撤回")
    void testUnauthorizedWithdraw() {
        setupPurchaseTemplate();

        ProcessInstance instance = engineService.startProcess(buildStartDTO(3000));

        BizException ex = assertThrows(BizException.class,
                () -> engineService.withdraw(instance.getId(), 999L, "其他人"));
        assertEquals("只有发起人可以撤回流程", ex.getMessage());
    }

    @Test
    @Order(11)
    @DisplayName("已审批后无法撤回")
    void testWithdrawAfterApproval() {
        setupPurchaseTemplate();

        ProcessInstance instance = engineService.startProcess(buildStartDTO(3000));
        List<WfTask> tasks = engineService.getTasksByInstance(instance.getId());

        // 主管先审批
        ApprovalDTO dto = new ApprovalDTO();
        dto.setTaskId(tasks.get(0).getId());
        dto.setOperatorId(MANAGER_ID);
        dto.setOperatorName("李主管");
        dto.setComment("同意");
        engineService.approve(dto);

        // 发起人尝试撤回 - 流程已结束
        BizException ex = assertThrows(BizException.class,
                () -> engineService.withdraw(instance.getId(), INITIATOR_ID, "张三"));
        assertEquals("流程已结束，无法撤回", ex.getMessage());
    }

    @Test
    @Order(12)
    @DisplayName("未发布的模板不能发起流程")
    void testUnpublishedTemplate() {
        // 创建模板但不发布
        TemplateCreateDTO tmpl = new TemplateCreateDTO();
        tmpl.setTemplateKey("UNPUBLISHED");
        tmpl.setName("未发布模板");
        templateService.createTemplate(tmpl);

        ProcessStartDTO start = new ProcessStartDTO();
        start.setTemplateKey("UNPUBLISHED");
        start.setTitle("测试");
        start.setInitiatorId(1L);
        start.setFormData(new HashMap<>());

        BizException ex = assertThrows(BizException.class, () -> engineService.startProcess(start));
        assertEquals("模板未发布，无法发起流程", ex.getMessage());
    }

    // ========== 版本冻结测试 ==========

    @Test
    @Order(13)
    @DisplayName("流程实例冻结模板版本，模板修改不影响旧单据")
    void testVersionFreeze() {
        setupPurchaseTemplate();

        // 发起流程（使用 v1）
        ProcessInstance instance = engineService.startProcess(buildStartDTO(3000));
        Long frozenVersionId = instance.getTemplateVersionId();

        // 修改模板并发布 v2
        var template = templateService.getByKey("PURCHASE");
        var v2 = templateService.publishVersion(template.getId(), 999L);

        // 旧流程实例仍然使用 v1
        ProcessInstance old = engineService.getInstance(instance.getId());
        assertEquals(frozenVersionId, old.getTemplateVersionId());
        assertNotEquals(v2.getId(), old.getTemplateVersionId());
    }
}
