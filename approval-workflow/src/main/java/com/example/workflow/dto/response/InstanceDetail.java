package com.example.workflow.dto.response;

import com.example.workflow.domain.entity.WfFormData;
import com.example.workflow.domain.entity.WfTask;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 流程实例详情
 */
@Data
public class InstanceDetail {
    private Long instanceId;
    private String instanceNo;
    private String title;
    private String templateCode;
    private String templateName;
    private Integer templateVersion;
    private String status;
    private String currentNodeId;
    private String currentNodeName;
    private Long initiatorId;
    private String initiatorName;
    private LocalDateTime createTime;
    private LocalDateTime finishTime;

    /** 冻结的表单配置JSON（来自实例创建时的模板版本快照） */
    private String formConfig;

    /** 冻结的流程定义JSON（来自实例创建时的模板版本快照） */
    private String processDefinition;

    /** 表单数据 */
    private List<WfFormData> formDataList;

    /** 当前待办任务 */
    private List<WfTask> pendingTasks;

    /** 审批记录 */
    private List<ApprovalRecord> approvalRecords;

    @Data
    public static class ApprovalRecord {
        private String nodeName;
        private String operatorName;
        private String actionType;
        private String comment;
        private LocalDateTime operateTime;
    }
}
