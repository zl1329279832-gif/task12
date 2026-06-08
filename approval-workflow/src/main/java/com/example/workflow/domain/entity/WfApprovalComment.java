package com.example.workflow.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 审批意见表
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wf_approval_comment")
public class WfApprovalComment extends BaseEntity {

    /** 流程实例ID */
    private Long instanceId;

    /** 任务ID */
    private Long taskId;

    /** 节点ID */
    private String nodeId;

    /** 节点名称 */
    private String nodeName;

    /** 操作人ID */
    private Long operatorId;

    /** 操作人姓名 */
    private String operatorName;

    /** 操作类型：SUBMIT提交、APPROVE通过、REJECT驳回、DELEGATE转交、WITHDRAW撤回、CANCEL取消 */
    private String actionType;

    /** 意见内容 */
    private String content;

    /** 目标节点ID（驳回时使用） */
    private String targetNodeId;
}
