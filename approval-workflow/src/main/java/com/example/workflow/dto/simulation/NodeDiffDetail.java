package com.example.workflow.dto.simulation;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 节点差异详情
 */
@Data
@Builder
public class NodeDiffDetail {

    /** 节点ID */
    private String nodeId;

    /** 节点名称 */
    private String nodeName;

    /** 变更类型: ADDED, REMOVED, MODIFIED */
    private String changeType;

    /** 版本A的属性（ADDED时为null） */
    private Map<String, Object> propertiesA;

    /** 版本B的属性（REMOVED时为null） */
    private Map<String, Object> propertiesB;

    /** 变更的属性列表 */
    private List<String> changedProperties;
}
