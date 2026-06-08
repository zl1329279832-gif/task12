package com.example.workflow.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 流程实例表
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wf_instance")
public class WfInstance extends BaseEntity {

    /** 模板ID */
    private Long templateId;

    /** 模板版本ID（冻结版本） */
    private Long templateVersionId;

    /** 实例编号 */
    private String instanceNo;

    /** 标题 */
    private String title;

    /** 发起人ID */
    private Long initiatorId;

    /** 发起人姓名 */
    private String initiatorName;

    /** 发起人部门ID */
    private Long initiatorDeptId;

    /** 状态：RUNNING运行中、COMPLETED已完成、TERMINATED已终止、CANCELLED已取消 */
    private String status;

    /** 当前节点ID */
    private String currentNodeId;

    /** 当前节点名称 */
    private String currentNodeName;

    /** 完成时间 */
    private LocalDateTime finishTime;

    /** 表单数据快照JSON */
    private String formDataSnapshot;
}
