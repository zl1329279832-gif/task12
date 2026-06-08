package com.example.workflow.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 表单字段类型
 */
@Getter
@AllArgsConstructor
public enum FieldType {
    TEXT("TEXT", "单行文本"),
    TEXTAREA("TEXTAREA", "多行文本"),
    NUMBER("NUMBER", "数字"),
    DATE("DATE", "日期"),
    DATETIME("DATETIME", "日期时间"),
    SELECT("SELECT", "下拉选择"),
    MULTI_SELECT("MULTI_SELECT", "多选"),
    RADIO("RADIO", "单选"),
    CHECKBOX("CHECKBOX", "复选"),
    FILE("FILE", "文件"),
    USER("USER", "人员选择"),
    DEPT("DEPT", "部门选择"),
    AMOUNT("AMOUNT", "金额");

    private final String code;
    private final String desc;
}
