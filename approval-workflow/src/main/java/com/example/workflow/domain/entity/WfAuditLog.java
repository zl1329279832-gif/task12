package com.example.workflow.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 审计日志表
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wf_audit_log")
public class WfAuditLog extends BaseEntity {

    /** 流程实例ID */
    private Long instanceId;

    /** 模板ID */
    private Long templateId;

    /** 模板版本ID（冻结版本快照） */
    private Long templateVersionId;

    /** 操作人ID */
    private Long operatorId;

    /** 操作人姓名 */
    private String operatorName;

    /** 操作类型 */
    private String operationType;

    /** 操作描述 */
    private String operationDesc;

    /** 请求参数JSON */
    private String requestParams;

    /** 响应结果JSON */
    private String responseResult;

    /** IP地址 */
    private String ipAddress;

    /** 耗时（毫秒） */
    private Long costTime;
}
