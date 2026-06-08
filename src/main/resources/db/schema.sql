-- 流程模板
CREATE TABLE IF NOT EXISTS wf_process_template (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_key VARCHAR(100) NOT NULL UNIQUE COMMENT '模板唯一标识',
    name VARCHAR(200) NOT NULL COMMENT '模板名称',
    category VARCHAR(50) COMMENT '分类: PURCHASE/EXPENSE/CONTRACT',
    description VARCHAR(500),
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/DISABLED',
    current_version INT NOT NULL DEFAULT 0,
    created_by BIGINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
) COMMENT='流程模板';

-- 模板版本
CREATE TABLE IF NOT EXISTS wf_template_version (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id BIGINT NOT NULL,
    version INT NOT NULL COMMENT '版本号',
    form_schema TEXT NOT NULL COMMENT '表单字段定义JSON快照',
    node_schema TEXT NOT NULL COMMENT '流程节点定义JSON快照',
    published_at DATETIME,
    published_by BIGINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_template_version (template_id, version)
) COMMENT='模板版本';

-- 表单字段定义（设计时，与模板关联，发布后快照到版本的form_schema）
CREATE TABLE IF NOT EXISTS wf_form_field (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id BIGINT NOT NULL,
    field_key VARCHAR(100) NOT NULL COMMENT '字段标识',
    field_name VARCHAR(200) NOT NULL COMMENT '字段显示名',
    field_type VARCHAR(50) NOT NULL COMMENT 'TEXT/NUMBER/DATE/SELECT/FILE/TEXTAREA',
    required TINYINT NOT NULL DEFAULT 0,
    options TEXT COMMENT '选项JSON，用于SELECT',
    default_value VARCHAR(500),
    sort_order INT NOT NULL DEFAULT 0,
    placeholder VARCHAR(200),
    validation_rule VARCHAR(500) COMMENT '校验规则JSON',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
) COMMENT='表单字段定义';

-- 流程节点定义（设计时）
CREATE TABLE IF NOT EXISTS wf_node_definition (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id BIGINT NOT NULL,
    node_key VARCHAR(100) NOT NULL COMMENT '节点唯一标识',
    node_name VARCHAR(200) NOT NULL,
    node_type VARCHAR(30) NOT NULL COMMENT 'START/APPROVAL/CONDITION/END',
    approve_type VARCHAR(30) COMMENT 'SEQUENTIAL/COUNTERSIGN/OR_SIGN',
    assignee_type VARCHAR(30) COMMENT 'ROLE/DEPT_HEAD/SUPERIOR/SPECIFIED_USER',
    assignee_value VARCHAR(500) COMMENT '审批人值:角色ID/用户ID等',
    timeout_hours INT COMMENT '超时时间（小时）',
    sort_order INT NOT NULL DEFAULT 0,
    next_node_key VARCHAR(100) COMMENT '默认下一节点',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
) COMMENT='流程节点定义';

-- 条件规则（条件节点的分支规则）
CREATE TABLE IF NOT EXISTS wf_condition_rule (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    node_id BIGINT NOT NULL COMMENT '所属条件节点ID',
    template_id BIGINT NOT NULL,
    rule_name VARCHAR(200),
    field_key VARCHAR(100) NOT NULL COMMENT '判断的表单字段',
    rule_operator VARCHAR(20) NOT NULL COMMENT 'EQ/NEQ/GT/GTE/LT/LTE/IN/CONTAINS',
    rule_value VARCHAR(500) NOT NULL COMMENT '比较值',
    target_node_key VARCHAR(100) NOT NULL COMMENT '满足条件跳转的节点',
    priority INT NOT NULL DEFAULT 0 COMMENT '优先级，越小越先判断',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
) COMMENT='条件规则';

-- 流程实例
CREATE TABLE IF NOT EXISTS wf_process_instance (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_no VARCHAR(50) NOT NULL UNIQUE COMMENT '流程编号',
    template_id BIGINT NOT NULL,
    template_version_id BIGINT NOT NULL COMMENT '冻结的版本ID',
    title VARCHAR(300) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'RUNNING' COMMENT 'RUNNING/APPROVED/REJECTED/CANCELLED/TERMINATED',
    current_node_key VARCHAR(100) COMMENT '当前节点',
    initiator_id BIGINT NOT NULL COMMENT '发起人',
    initiator_name VARCHAR(100),
    dept_id BIGINT COMMENT '发起人部门',
    form_data TEXT COMMENT '表单数据JSON',
    started_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
) COMMENT='流程实例';

-- 审批任务
CREATE TABLE IF NOT EXISTS wf_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id BIGINT NOT NULL,
    node_key VARCHAR(100) NOT NULL,
    node_name VARCHAR(200),
    task_type VARCHAR(30) NOT NULL COMMENT 'APPROVE/COUNTERSIGN/OR_SIGN',
    assignee_id BIGINT NOT NULL COMMENT '审批人ID',
    assignee_name VARCHAR(100),
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/APPROVED/REJECTED/TRANSFERRED/CANCELLED',
    remark VARCHAR(1000),
    transferred_from BIGINT COMMENT '转交来源',
    deadline DATETIME COMMENT '超时截止时间',
    handled_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
) COMMENT='审批任务';

-- 审批意见
CREATE TABLE IF NOT EXISTS wf_approval_comment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id BIGINT NOT NULL,
    task_id BIGINT,
    node_key VARCHAR(100),
    action_type VARCHAR(30) NOT NULL COMMENT 'APPROVE/REJECT/TRANSFER/WITHDRAW/RESUBMIT',
    remark VARCHAR(2000),
    operator_id BIGINT NOT NULL,
    operator_name VARCHAR(100),
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) COMMENT='审批意见';

-- 附件引用
CREATE TABLE IF NOT EXISTS wf_attachment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id BIGINT NOT NULL,
    field_key VARCHAR(100) COMMENT '关联的表单字段',
    file_name VARCHAR(300) NOT NULL,
    file_path VARCHAR(500) NOT NULL,
    file_size BIGINT,
    content_type VARCHAR(100),
    uploaded_by BIGINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
) COMMENT='附件引用';

-- 审计日志
CREATE TABLE IF NOT EXISTS wf_audit_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id BIGINT,
    template_id BIGINT,
    action_type VARCHAR(50) NOT NULL COMMENT '操作类型',
    detail VARCHAR(2000) COMMENT '操作详情',
    operator_id BIGINT,
    operator_name VARCHAR(100),
    ip_address VARCHAR(50),
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) COMMENT='审计日志';
