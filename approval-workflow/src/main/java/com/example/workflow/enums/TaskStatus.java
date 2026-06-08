package com.example.workflow.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 任务状态
 */
@Getter
@AllArgsConstructor
public enum TaskStatus {
    PENDING("PENDING", "待处理"),
    APPROVED("APPROVED", "已通过"),
    REJECTED("REJECTED", "已驳回"),
    DELEGATED("DELEGATED", "已转交"),
    CANCELLED("CANCELLED", "已取消");

    private final String code;
    private final String desc;
}
