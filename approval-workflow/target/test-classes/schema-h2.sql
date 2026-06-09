-- H2 兼容模式的建表脚本

CREATE TABLE IF NOT EXISTS wf_template (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_code    VARCHAR(64)  NOT NULL,
    template_name    VARCHAR(128) NOT NULL,
    description      VARCHAR(512),
    category_code    VARCHAR(64),
    current_version  INT          NOT NULL DEFAULT 0,
    status           VARCHAR(20)  NOT NULL DEFAULT 'DRAFT',
    form_config      CLOB,
    create_by        VARCHAR(64),
    create_time      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by        VARCHAR(64),
    update_time      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted          TINYINT      NOT NULL DEFAULT 0,
    UNIQUE (template_code)
);

CREATE TABLE IF NOT EXISTS wf_template_version (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id         BIGINT       NOT NULL,
    version             INT          NOT NULL,
    process_definition  CLOB         NOT NULL,
    form_config         CLOB         NOT NULL,
    change_log          VARCHAR(512),
    status              VARCHAR(20)  NOT NULL DEFAULT 'DRAFT',
    create_by           VARCHAR(64),
    create_time         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by           VARCHAR(64),
    update_time         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted             TINYINT      NOT NULL DEFAULT 0,
    UNIQUE (template_id, version)
);

CREATE TABLE IF NOT EXISTS wf_instance (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id           BIGINT       NOT NULL,
    template_version_id   BIGINT       NOT NULL,
    instance_no           VARCHAR(64)  NOT NULL,
    title                 VARCHAR(256) NOT NULL,
    initiator_id          BIGINT       NOT NULL,
    initiator_name        VARCHAR(64),
    initiator_dept_id     BIGINT,
    status                VARCHAR(20)  NOT NULL DEFAULT 'RUNNING',
    current_node_id       VARCHAR(64),
    current_node_name     VARCHAR(128),
    finish_time           TIMESTAMP,
    form_data_snapshot    CLOB,
    create_by             VARCHAR(64),
    create_time           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by             VARCHAR(64),
    update_time           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted               TINYINT      NOT NULL DEFAULT 0,
    UNIQUE (instance_no)
);

CREATE TABLE IF NOT EXISTS wf_task (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id           BIGINT       NOT NULL,
    node_id               VARCHAR(64)  NOT NULL,
    node_name             VARCHAR(128),
    task_type             VARCHAR(20)  NOT NULL DEFAULT 'APPROVAL',
    approver_id           BIGINT,
    approver_name         VARCHAR(64),
    approver_type         VARCHAR(20),
    status                VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    comment               CLOB,
    handle_time           TIMESTAMP,
    timeout_time          TIMESTAMP,
    is_timeout            TINYINT      NOT NULL DEFAULT 0,
    parent_task_id        BIGINT,
    countersign_total     INT,
    countersign_approved  INT          DEFAULT 0,
    create_by             VARCHAR(64),
    create_time           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by             VARCHAR(64),
    update_time           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted               TINYINT      NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS wf_form_data (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id  BIGINT       NOT NULL,
    field_code   VARCHAR(64)  NOT NULL,
    field_name   VARCHAR(128),
    field_type   VARCHAR(32),
    field_value  CLOB,
    create_by    VARCHAR(64),
    create_time  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by    VARCHAR(64),
    update_time  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted      TINYINT      NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS wf_approval_comment (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id    BIGINT       NOT NULL,
    task_id        BIGINT,
    node_id        VARCHAR(64),
    node_name      VARCHAR(128),
    operator_id    BIGINT       NOT NULL,
    operator_name  VARCHAR(64),
    action_type    VARCHAR(20)  NOT NULL,
    content        CLOB,
    target_node_id VARCHAR(64),
    create_by      VARCHAR(64),
    create_time    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by      VARCHAR(64),
    update_time    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted        TINYINT      NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS wf_attachment (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id  BIGINT       NOT NULL,
    task_id      BIGINT,
    file_name    VARCHAR(256) NOT NULL,
    file_path    VARCHAR(512) NOT NULL,
    file_size    BIGINT,
    file_type    VARCHAR(64),
    biz_type     VARCHAR(20)  DEFAULT 'FORM',
    create_by    VARCHAR(64),
    create_time  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by    VARCHAR(64),
    update_time  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted      TINYINT      NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS wf_audit_log (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id       BIGINT,
    template_id       BIGINT,
    template_version_id BIGINT,
    operator_id       BIGINT       NOT NULL,
    operator_name   VARCHAR(64),
    operation_type  VARCHAR(32)  NOT NULL,
    operation_desc  VARCHAR(512),
    request_params  CLOB,
    response_result CLOB,
    ip_address      VARCHAR(64),
    cost_time       BIGINT,
    create_by       VARCHAR(64),
    create_time     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by       VARCHAR(64),
    update_time     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted         TINYINT      NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS sys_user (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    username    VARCHAR(64)  NOT NULL,
    real_name   VARCHAR(64)  NOT NULL,
    dept_id     BIGINT,
    superior_id BIGINT,
    roles       VARCHAR(256),
    deleted     TINYINT      NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS sys_dept (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    dept_name   VARCHAR(128) NOT NULL,
    parent_id   BIGINT       DEFAULT 0,
    leader_id   BIGINT,
    deleted     TINYINT      NOT NULL DEFAULT 0
);

-- 初始化测试数据
INSERT INTO sys_dept (id, dept_name, parent_id, leader_id) VALUES
(1, '总公司', 0, NULL),
(2, '技术部', 1, 2),
(3, '财务部', 1, 5);

INSERT INTO sys_user (id, username, real_name, dept_id, superior_id, roles) VALUES
(1, 'zhangsan', '张三', 2, 2, 'EMPLOYEE'),
(2, 'lisi', '李四', 2, NULL, 'MANAGER'),
(3, 'wangwu', '王五', 2, NULL, 'EMPLOYEE'),
(4, 'zhaoliu', '赵六', 3, 5, 'EMPLOYEE'),
(5, 'sunqi', '孙七', 3, NULL, 'FINANCE_MANAGER'),
(6, 'admin', '管理员', 1, NULL, 'ADMIN');
