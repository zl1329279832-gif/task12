package com.example.workflow.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 表单数据表
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wf_form_data")
public class WfFormData extends BaseEntity {

    /** 流程实例ID */
    private Long instanceId;

    /** 字段编码 */
    private String fieldCode;

    /** 字段名称 */
    private String fieldName;

    /** 字段类型 */
    private String fieldType;

    /** 字段值 */
    private String fieldValue;
}
