package com.example.workflow.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 审批任务表
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wf_task")
public class WfTask extends BaseEntity {

    /** 流程实例ID */
    private Long instanceId;

    /** 节点ID */
    private String nodeId;

    /** 节点名称 */
    private String nodeName;

    /** 任务类型：APPROVAL审批、CC抄送 */
    private String taskType;

    /** 审批人ID */
    private Long approverId;

    /** 审批人姓名 */
    private String approverName;

    /** 审批人类型：ROLE角色、DEPT_HEAD部门负责人、SUPERIOR上级、SPECIFIED指定人员 */
    private String approverType;

    /** 状态：PENDING待处理、APPROVED已通过、REJECTED已驳回、DELEGATED已转交、CANCELLED已取消 */
    private String status;

    /** 意见 */
    private String comment;

    /** 处理时间 */
    private LocalDateTime handleTime;

    /** 超时时间 */
    private LocalDateTime timeoutTime;

    /** 是否已超时 */
    private Boolean isTimeout;

    /** 父任务ID（用于转交） */
    private Long parentTaskId;

    /** 会签总数 */
    private Integer countersignTotal;

    /** 会签通过数 */
    private Integer countersignApproved;
}
