package com.example.workflow.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 流程模板表
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wf_template")
public class WfTemplate extends BaseEntity {

    /** 模板编码 */
    private String templateCode;

    /** 模板名称 */
    private String templateName;

    /** 模板描述 */
    private String description;

    /** 分类编码 */
    private String categoryCode;

    /** 当前版本号 */
    private Integer currentVersion;

    /** 状态：DRAFT草稿、PUBLISHED已发布、DISABLED已停用 */
    private String status;

    /** 表单配置JSON */
    private String formConfig;
}
