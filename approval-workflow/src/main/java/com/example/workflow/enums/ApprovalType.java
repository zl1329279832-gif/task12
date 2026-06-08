package com.example.workflow.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 节点审批类型
 */
@Getter
@AllArgsConstructor
public enum ApprovalType {
    OR_SIGN("OR_SIGN", "或签（一人通过即可）"),
    COUNTERSIGN("COUNTERSIGN", "会签（需全部通过）"),
    SEQUENTIAL("SEQUENTIAL", "依次审批");

    private final String code;
    private final String desc;
}
