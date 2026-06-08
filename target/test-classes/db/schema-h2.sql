-- H2 compatible schema for testing

CREATE TABLE IF NOT EXISTS wf_process_template (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_key VARCHAR(100) NOT NULL UNIQUE,
    name VARCHAR(200) NOT NULL,
    category VARCHAR(50),
    description VARCHAR(500),
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    current_version INT NOT NULL DEFAULT 0,
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS wf_template_version (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id BIGINT NOT NULL,
    version INT NOT NULL,
    form_schema CLOB NOT NULL,
    node_schema CLOB NOT NULL,
    published_at TIMESTAMP,
    published_by BIGINT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (template_id, version)
);

CREATE TABLE IF NOT EXISTS wf_form_field (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id BIGINT NOT NULL,
    field_key VARCHAR(100) NOT NULL,
    field_name VARCHAR(200) NOT NULL,
    field_type VARCHAR(50) NOT NULL,
    required TINYINT NOT NULL DEFAULT 0,
    options CLOB,
    default_value VARCHAR(500),
    sort_order INT NOT NULL DEFAULT 0,
    placeholder VARCHAR(200),
    validation_rule VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS wf_node_definition (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id BIGINT NOT NULL,
    node_key VARCHAR(100) NOT NULL,
    node_name VARCHAR(200) NOT NULL,
    node_type VARCHAR(30) NOT NULL,
    approve_type VARCHAR(30),
    assignee_type VARCHAR(30),
    assignee_value VARCHAR(500),
    timeout_hours INT,
    sort_order INT NOT NULL DEFAULT 0,
    next_node_key VARCHAR(100),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS wf_condition_rule (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    node_id BIGINT NOT NULL,
    template_id BIGINT NOT NULL,
    rule_name VARCHAR(200),
    field_key VARCHAR(100) NOT NULL,
    rule_operator VARCHAR(20) NOT NULL,
    rule_value VARCHAR(500) NOT NULL,
    target_node_key VARCHAR(100) NOT NULL,
    priority INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS wf_process_instance (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_no VARCHAR(50) NOT NULL UNIQUE,
    template_id BIGINT NOT NULL,
    template_version_id BIGINT NOT NULL,
    title VARCHAR(300) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'RUNNING',
    current_node_key VARCHAR(100),
    initiator_id BIGINT NOT NULL,
    initiator_name VARCHAR(100),
    dept_id BIGINT,
    form_data CLOB,
    started_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS wf_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id BIGINT NOT NULL,
    node_key VARCHAR(100) NOT NULL,
    node_name VARCHAR(200),
    task_type VARCHAR(30) NOT NULL,
    assignee_id BIGINT NOT NULL,
    assignee_name VARCHAR(100),
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    remark VARCHAR(1000),
    transferred_from BIGINT,
    deadline TIMESTAMP,
    handled_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS wf_approval_comment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id BIGINT NOT NULL,
    task_id BIGINT,
    node_key VARCHAR(100),
    action_type VARCHAR(30) NOT NULL,
    remark VARCHAR(2000),
    operator_id BIGINT NOT NULL,
    operator_name VARCHAR(100),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS wf_attachment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id BIGINT NOT NULL,
    field_key VARCHAR(100),
    file_name VARCHAR(300) NOT NULL,
    file_path VARCHAR(500) NOT NULL,
    file_size BIGINT,
    content_type VARCHAR(100),
    uploaded_by BIGINT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS wf_audit_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    instance_id BIGINT,
    template_id BIGINT,
    action_type VARCHAR(50) NOT NULL,
    detail VARCHAR(2000),
    operator_id BIGINT,
    operator_name VARCHAR(100),
    ip_address VARCHAR(50),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
