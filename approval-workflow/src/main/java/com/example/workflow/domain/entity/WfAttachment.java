package com.example.workflow.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 附件引用表
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wf_attachment")
public class WfAttachment extends BaseEntity {

    /** 流程实例ID */
    private Long instanceId;

    /** 任务ID */
    private Long taskId;

    /** 文件名称 */
    private String fileName;

    /** 文件路径 */
    private String filePath;

    /** 文件大小（字节） */
    private Long fileSize;

    /** 文件类型 */
    private String fileType;

    /** 业务类型：FORM表单、COMMENT意见、TASK任务 */
    private String bizType;
}
