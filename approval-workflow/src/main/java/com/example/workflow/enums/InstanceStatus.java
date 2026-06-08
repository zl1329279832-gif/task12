package com.example.workflow.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 流程实例状态
 */
@Getter
@AllArgsConstructor
public enum InstanceStatus {
    RUNNING("RUNNING", "运行中"),
    COMPLETED("COMPLETED", "已完成"),
    TERMINATED("TERMINATED", "已终止"),
    CANCELLED("CANCELLED", "已取消");

    private final String code;
    private final String desc;
}
