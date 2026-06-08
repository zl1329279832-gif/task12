package com.example.workflow.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 条件操作符
 */
@Getter
@AllArgsConstructor
public enum ConditionOperator {
    GT("GT", "大于"),
    GTE("GTE", "大于等于"),
    LT("LT", "小于"),
    LTE("LTE", "小于等于"),
    EQ("EQ", "等于"),
    NEQ("NEQ", "不等于"),
    IN("IN", "包含"),
    NOT_IN("NOT_IN", "不包含");

    private final String code;
    private final String desc;
}
