package com.example.workflow.dto.simulation;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 版本差异响应
 */
@Data
@Builder
public class VersionDiffResponse {

    private Long templateId;
    private Long versionIdA;
    private Long versionIdB;
    private Integer versionNumberA;
    private Integer versionNumberB;

    /** 新增的节点 */
    private List<NodeDiffDetail> addedNodes;

    /** 删除的节点 */
    private List<NodeDiffDetail> removedNodes;

    /** 修改的节点 */
    private List<NodeDiffDetail> changedNodes;

    /** 新增的边 */
    private List<EdgeDiffDetail> addedEdges;

    /** 删除的边 */
    private List<EdgeDiffDetail> removedEdges;

    /** 修改的边 */
    private List<EdgeDiffDetail> changedEdges;

    /** 路由差异（基于测试数据） */
    private List<RoutingDiffDetail> routingDiffs;

    /** 结构是否完全相同 */
    private boolean structurallyIdentical;

    /** 行为是否完全相同 */
    private boolean behaviorallyIdentical;
}
