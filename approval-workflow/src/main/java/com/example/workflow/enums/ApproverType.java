package com.example.workflow.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 审批人来源类型
 */
@Getter
@AllArgsConstructor
public enum ApproverType {
    ROLE("ROLE", "指定角色"),
    DEPT_HEAD("DEPT_HEAD", "部门负责人"),
    SUPERIOR("SUPERIOR", "发起人上级"),
    SPECIFIED("SPECIFIED", "指定人员"),
    FORM_FIELD("FORM_FIELD", "表单字段");

    private final String code;
    private final String desc;
}
