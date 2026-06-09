package com.example.workflow.dto.simulation;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 路由差异详情
 */
@Data
@Builder
public class RoutingDiffDetail {

    /** 表单数据索引 */
    private int formDataIndex;

    /** 表单数据 */
    private Map<String, Object> formData;

    /** 版本A的路径（有序节点ID列表） */
    private List<String> pathA;

    /** 版本B的路径（有序节点ID列表） */
    private List<String> pathB;

    /** 路径是否相同 */
    private boolean pathsIdentical;

    /** 首次分叉的节点ID */
    private String firstDivergenceNodeId;
}
