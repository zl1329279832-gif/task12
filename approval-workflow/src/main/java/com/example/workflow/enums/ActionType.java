package com.example.workflow.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 操作类型
 */
@Getter
@AllArgsConstructor
public enum ActionType {
    SUBMIT("SUBMIT", "提交"),
    APPROVE("APPROVE", "通过"),
    REJECT("REJECT", "驳回"),
    DELEGATE("DELEGATE", "转交"),
    WITHDRAW("WITHDRAW", "撤回"),
    CANCEL("CANCEL", "取消"),
    TIMEOUT("TIMEOUT", "超时"),
    SIMULATE("SIMULATE", "流程模拟"),
    VERSION_DIFF("VERSION_DIFF", "版本对比");

    private final String code;
    private final String desc;
}
