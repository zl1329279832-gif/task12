-- ============================================================
-- 企业审批流与动态表单系统 - 数据库建表脚本
-- MySQL 8.0+, 字符集 utf8mb4
-- ============================================================

CREATE DATABASE IF NOT EXISTS approval_workflow
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_general_ci;

USE approval_workflow;

-- -----------------------------------------------------------
-- 1. 流程模板表
-- -----------------------------------------------------------
CREATE TABLE wf_template (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_code    VARCHAR(64)  NOT NULL COMMENT '模板编码（唯一）',
    template_name    VARCHAR(128) NOT NULL COMMENT '模板名称',
    description      VARCHAR(512) DEFAULT NULL COMMENT '描述',
    category_code    VARCHAR(64)  DEFAULT NULL COMMENT '分类编码',
    current_version  INT          NOT NULL DEFAULT 0 COMMENT '当前版本号',
    status           VARCHAR(20)  NOT NULL DEFAULT 'DRAFT' COMMENT '状态：DRAFT/PUBLISHED/DISABLED',
    form_config      JSON         DEFAULT NULL COMMENT '表单配置JSON',
    create_by        VARCHAR(64)  DEFAULT NULL,
    create_time      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by        VARCHAR(64)  DEFAULT NULL,
    update_time      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted          TINYINT      NOT NULL DEFAULT 0,
    UNIQUE KEY uk_template_code (template_code)
) ENGINE=InnoDB COMMENT='流程模板表';

-- -----------------------------------------------------------
-- 2. 模板版本表（发布时冻结快照）
-- -----------------------------------------------------------
CREATE TABLE wf_template_version (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id         BIGINT       NOT NULL COMMENT '模板ID',
    version             INT          NOT NULL COMMENT '版本号',
    process_definition  JSON         NOT NULL COMMENT '流程定义JSON（节点、连线、条件）',
    form_config         JSON         NOT NULL COMMENT '表单配置快照',
    change_log          VARCHAR(512) DEFAULT NULL COMMENT '变更说明',
    status              VARCHAR(20)  NOT NULL DEFAULT 'DRAFT',
    create_by           VARCHAR(64)  DEFAULT NULL,
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by           VARCHAR(64)  DEFAULT NULL,
    update_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted             TINYINT      NOT NULL DEFAULT 0,
    UNIQUE KEY uk_template_version (template_id, version),
    INDEX idx_template_id (template_id)
) ENGINE=InnoDB COMMENT='模板版本表';

-- -----------------------------------------------------------
-- 3. 流程实例表（发起时冻结模板版本）
-- -----------------------------------------------------------
CREATE TABLE wf_instance (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id           BIGINT       NOT NULL COMMENT '模板ID',
    template_version_id   BIGINT       NOT NULL COMMENT '冻结的模板版本ID',
    instance_no           VARCHAR(64)  NOT NULL COMMENT '实例编号',
    title                 VARCHAR(256) NOT NULL COMMENT '标题',
    initiator_id          BIGINT       NOT NULL COMMENT '发起人ID',
    initiator_name        VARCHAR(64)  DEFAULT NULL,
    initiator_dept_id     BIGINT       DEFAULT NULL,
    status                VARCHAR(20)  NOT NULL DEFAULT 'RUNNING' COMMENT 'RUNNING/COMPLETED/TERMINATED/CANCELLED',
    current_node_id       VARCHAR(64)  DEFAULT NULL COMMENT '当前节点ID',
    current_node_name     VARCHAR(128) DEFAULT NULL,
    finish_time           DATETIME     DEFAULT NULL,
    form_data_snapshot    JSON         DEFAULT NULL COMMENT '表单数据快照',
    create_by             VARCHAR(64)  DEFAULT NULL,
    create_time           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by             VARCHAR(64)  DEFAULT NULL,
    update_time           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted               TINYINT      NOT NULL DEFAULT 0,
    UNIQUE KEY uk_instance_no (instance_no),
    INDEX idx_template_id (template_id),
    INDEX idx_initiator (initiator_id),
    INDEX idx_status (status)
) ENGINE=InnoDB COMMENT='流程实例表';

-- -----------------------------------------------------------
-- 4. 审批任务表
-- -----------------------------------------------------------
CREATE TABLE wf_task (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id           BIGINT       NOT NULL COMMENT '流程实例ID',
    node_id               VARCHAR(64)  NOT NULL COMMENT '节点ID',
    node_name             VARCHAR(128) DEFAULT NULL,
    task_type             VARCHAR(20)  NOT NULL DEFAULT 'APPROVAL' COMMENT 'APPROVAL/CC',
    approver_id           BIGINT       DEFAULT NULL COMMENT '审批人ID',
    approver_name         VARCHAR(64)  DEFAULT NULL,
    approver_type         VARCHAR(20)  DEFAULT NULL COMMENT 'ROLE/DEPT_HEAD/SUPERIOR/SPECIFIED',
    status                VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/APPROVED/REJECTED/DELEGATED/CANCELLED',
    comment               TEXT         DEFAULT NULL,
    handle_time           DATETIME     DEFAULT NULL,
    timeout_time          DATETIME     DEFAULT NULL,
    is_timeout            TINYINT      NOT NULL DEFAULT 0,
    parent_task_id        BIGINT       DEFAULT NULL COMMENT '父任务ID（转交）',
    countersign_total     INT          DEFAULT NULL COMMENT '会签总数',
    countersign_approved  INT          DEFAULT 0 COMMENT '会签已通过数',
    create_by             VARCHAR(64)  DEFAULT NULL,
    create_time           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by             VARCHAR(64)  DEFAULT NULL,
    update_time           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted               TINYINT      NOT NULL DEFAULT 0,
    INDEX idx_instance_id (instance_id),
    INDEX idx_approver_id (approver_id),
    INDEX idx_status (status),
    INDEX idx_timeout (timeout_time, is_timeout)
) ENGINE=InnoDB COMMENT='审批任务表';

-- -----------------------------------------------------------
-- 5. 表单数据表
-- -----------------------------------------------------------
CREATE TABLE wf_form_data (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id  BIGINT       NOT NULL COMMENT '流程实例ID',
    field_code   VARCHAR(64)  NOT NULL COMMENT '字段编码',
    field_name   VARCHAR(128) DEFAULT NULL COMMENT '字段名称',
    field_type   VARCHAR(32)  DEFAULT NULL COMMENT '字段类型',
    field_value  TEXT         DEFAULT NULL COMMENT '字段值',
    create_by    VARCHAR(64)  DEFAULT NULL,
    create_time  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by    VARCHAR(64)  DEFAULT NULL,
    update_time  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted      TINYINT      NOT NULL DEFAULT 0,
    INDEX idx_instance_id (instance_id)
) ENGINE=InnoDB COMMENT='表单数据表';

-- -----------------------------------------------------------
-- 6. 审批意见表
-- -----------------------------------------------------------
CREATE TABLE wf_approval_comment (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id    BIGINT       NOT NULL COMMENT '流程实例ID',
    task_id        BIGINT       DEFAULT NULL COMMENT '任务ID',
    node_id        VARCHAR(64)  DEFAULT NULL,
    node_name      VARCHAR(128) DEFAULT NULL,
    operator_id    BIGINT       NOT NULL COMMENT '操作人ID',
    operator_name  VARCHAR(64)  DEFAULT NULL,
    action_type    VARCHAR(20)  NOT NULL COMMENT 'SUBMIT/APPROVE/REJECT/DELEGATE/WITHDRAW/CANCEL',
    content        TEXT         DEFAULT NULL COMMENT '意见内容',
    target_node_id VARCHAR(64)  DEFAULT NULL COMMENT '目标节点ID（驳回使用）',
    create_by      VARCHAR(64)  DEFAULT NULL,
    create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by      VARCHAR(64)  DEFAULT NULL,
    update_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted        TINYINT      NOT NULL DEFAULT 0,
    INDEX idx_instance_id (instance_id),
    INDEX idx_task_id (task_id)
) ENGINE=InnoDB COMMENT='审批意见表';

-- -----------------------------------------------------------
-- 7. 附件引用表
-- -----------------------------------------------------------
CREATE TABLE wf_attachment (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id  BIGINT       NOT NULL COMMENT '流程实例ID',
    task_id      BIGINT       DEFAULT NULL,
    file_name    VARCHAR(256) NOT NULL COMMENT '文件名',
    file_path    VARCHAR(512) NOT NULL COMMENT '文件路径',
    file_size    BIGINT       DEFAULT NULL COMMENT '文件大小（字节）',
    file_type    VARCHAR(64)  DEFAULT NULL COMMENT 'MIME类型',
    biz_type     VARCHAR(20)  DEFAULT 'FORM' COMMENT 'FORM/COMMENT/TASK',
    create_by    VARCHAR(64)  DEFAULT NULL,
    create_time  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by    VARCHAR(64)  DEFAULT NULL,
    update_time  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted      TINYINT      NOT NULL DEFAULT 0,
    INDEX idx_instance_id (instance_id)
) ENGINE=InnoDB COMMENT='附件引用表';

-- -----------------------------------------------------------
-- 8. 审计日志表
-- -----------------------------------------------------------
CREATE TABLE wf_audit_log (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id       BIGINT       DEFAULT NULL,
    template_id       BIGINT       DEFAULT NULL,
    template_version_id BIGINT     DEFAULT NULL COMMENT '冻结的模板版本ID',
    operator_id       BIGINT       NOT NULL,
    operator_name   VARCHAR(64)  DEFAULT NULL,
    operation_type  VARCHAR(32)  NOT NULL COMMENT '操作类型',
    operation_desc  VARCHAR(512) DEFAULT NULL COMMENT '操作描述',
    request_params  JSON         DEFAULT NULL,
    response_result JSON         DEFAULT NULL,
    ip_address      VARCHAR(64)  DEFAULT NULL,
    cost_time       BIGINT       DEFAULT NULL COMMENT '耗时(ms)',
    create_by       VARCHAR(64)  DEFAULT NULL,
    create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by       VARCHAR(64)  DEFAULT NULL,
    update_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted         TINYINT      NOT NULL DEFAULT 0,
    INDEX idx_instance_id (instance_id),
    INDEX idx_operator_id (operator_id),
    INDEX idx_create_time (create_time)
) ENGINE=InnoDB COMMENT='审计日志表';

-- -----------------------------------------------------------
-- 9. 辅助表：用户（简化，实际应对接企业用户中心）
-- -----------------------------------------------------------
CREATE TABLE sys_user (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    username    VARCHAR(64)  NOT NULL,
    real_name   VARCHAR(64)  NOT NULL,
    dept_id     BIGINT       DEFAULT NULL,
    superior_id BIGINT       DEFAULT NULL COMMENT '直属上级ID',
    roles       VARCHAR(256) DEFAULT NULL COMMENT '角色列表（逗号分隔）'
) ENGINE=InnoDB COMMENT='系统用户表';

-- -----------------------------------------------------------
-- 10. 辅助表：部门
-- -----------------------------------------------------------
CREATE TABLE sys_dept (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    dept_name   VARCHAR(128) NOT NULL,
    parent_id   BIGINT       DEFAULT 0,
    leader_id   BIGINT       DEFAULT NULL COMMENT '部门负责人ID'
) ENGINE=InnoDB COMMENT='部门表';

-- -----------------------------------------------------------
-- 初始化演示数据
-- -----------------------------------------------------------
INSERT INTO sys_dept (id, dept_name, parent_id, leader_id) VALUES
(1, '总公司', 0, NULL),
(2, '技术部', 1, 3),
(3, '财务部', 1, 5);

INSERT INTO sys_user (id, username, real_name, dept_id, superior_id, roles) VALUES
(1, 'zhangsan', '张三', 2, 2, 'EMPLOYEE'),
(2, 'lisi',     '李四', 2, NULL, 'MANAGER'),
(3, 'wangwu',   '王五', 2, NULL, 'EMPLOYEE'),
(4, 'zhaoliu',  '赵六', 3, 5, 'EMPLOYEE'),
(5, 'sunqi',    '孙七', 3, NULL, 'FINANCE_MANAGER'),
(6, 'admin',    '管理员', 1, NULL, 'ADMIN');
