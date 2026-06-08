package com.example.workflow.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 模板版本表
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wf_template_version")
public class WfTemplateVersion extends BaseEntity {

    /** 模板ID */
    private Long templateId;

    /** 版本号 */
    private Integer version;

    /** 流程定义JSON */
    private String processDefinition;

    /** 表单配置JSON */
    private String formConfig;

    /** 变更说明 */
    private String changeLog;

    /** 状态：DRAFT草稿、PUBLISHED已发布 */
    private String status;
}
