CREATE TABLE IF NOT EXISTS t_nm_group (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(500),
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE (name)
);

CREATE TABLE IF NOT EXISTS t_nm_tag (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(64) NOT NULL,
    color CHAR(7) NOT NULL DEFAULT '#4B7BEC',
    description VARCHAR(500),
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE (name)
);

CREATE TABLE IF NOT EXISTS t_nm_node (
    id BIGINT NOT NULL AUTO_INCREMENT,
    node_uid VARCHAR(64) NOT NULL,
    agent_id VARCHAR(128) NOT NULL,
    name VARCHAR(128) NOT NULL,
    node_type VARCHAR(16) NOT NULL DEFAULT 'HOST',
    agent_url VARCHAR(512) NOT NULL,
    group_id BIGINT,
    status VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN',
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    tls_skip_verify TINYINT(1) NOT NULL DEFAULT 0,
    last_success_time DATETIME(3),
    last_error VARCHAR(1000),
    os VARCHAR(64),
    arch VARCHAR(32),
    agent_version VARCHAR(32),
    hostname VARCHAR(255),
    platform VARCHAR(128),
    ip_address VARCHAR(64),
    ip_addresses TEXT,
    cpu_cores INT NOT NULL DEFAULT 0,
    uptime_seconds BIGINT NOT NULL DEFAULT 0,
    cpu_percent DOUBLE,
    memory_total_bytes BIGINT NOT NULL DEFAULT 0,
    memory_used_bytes BIGINT NOT NULL DEFAULT 0,
    memory_percent DOUBLE,
    disk_total_bytes BIGINT NOT NULL DEFAULT 0,
    disk_used_bytes BIGINT NOT NULL DEFAULT 0,
    disk_percent DOUBLE,
    create_by VARCHAR(64),
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE (node_uid),
    UNIQUE (agent_id)
);

CREATE TABLE IF NOT EXISTS t_nm_node_tag (
    node_id BIGINT NOT NULL,
    tag_id BIGINT NOT NULL,
    PRIMARY KEY (node_id, tag_id)
);

CREATE TABLE IF NOT EXISTS t_nm_task (
    id BIGINT NOT NULL AUTO_INCREMENT,
    task_uid VARCHAR(64) NOT NULL,
    name VARCHAR(255) NOT NULL,
    task_type VARCHAR(32) NOT NULL,
    status VARCHAR(24) NOT NULL,
    record_type VARCHAR(16) NOT NULL DEFAULT 'DEFINITION',
    schedule_mode VARCHAR(16),
    scheduled_time DATETIME(3),
    trigger_type VARCHAR(16),
    payload_json MEDIUMTEXT,
    total_targets INT NOT NULL DEFAULT 0,
    success_targets INT NOT NULL DEFAULT 0,
    failed_targets INT NOT NULL DEFAULT 0,
    create_by VARCHAR(64),
    retry_of_task_id BIGINT,
    cron_expr VARCHAR(128),
    schedule_enabled TINYINT(1) NOT NULL DEFAULT 0,
    next_run_time DATETIME(3),
    last_run_time DATETIME(3),
    last_run_status VARCHAR(24),
    schedule_run_of_task_id BIGINT,
    file_id BIGINT,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    start_time DATETIME(3),
    finish_time DATETIME(3),
    PRIMARY KEY (id),
    UNIQUE (task_uid)
);

CREATE TABLE IF NOT EXISTS t_nm_task_target (
    id BIGINT NOT NULL AUTO_INCREMENT,
    task_id BIGINT NOT NULL,
    node_id BIGINT NOT NULL,
    node_uid VARCHAR(64),
    node_name VARCHAR(128),
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    progress_percent INT NOT NULL DEFAULT 0,
    agent_job_id VARCHAR(128),
    error_summary VARCHAR(1000),
    result_json MEDIUMTEXT,
    started_at DATETIME(3),
    finished_at DATETIME(3),
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS t_nm_task_event (
    id BIGINT NOT NULL AUTO_INCREMENT,
    task_id BIGINT NOT NULL,
    target_id BIGINT,
    event_type VARCHAR(32) NOT NULL,
    message VARCHAR(1000),
    detail_json MEDIUMTEXT,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS t_nm_file (
    id BIGINT NOT NULL AUTO_INCREMENT,
    file_uid VARCHAR(64) NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    size BIGINT NOT NULL DEFAULT 0,
    mode VARCHAR(8) NOT NULL DEFAULT '0644',
    overwrite TINYINT(1) NOT NULL DEFAULT 0,
    chunk_size INT NOT NULL DEFAULT 8388608,
    status VARCHAR(16) NOT NULL DEFAULT 'UPLOADING',
    object_prefix VARCHAR(512) NOT NULL,
    owner_task_uid VARCHAR(64),
    create_by VARCHAR(64),
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    complete_time DATETIME(3),
    PRIMARY KEY (id),
    UNIQUE (file_uid)
);

CREATE TABLE IF NOT EXISTS t_nm_file_part (
    id BIGINT NOT NULL AUTO_INCREMENT,
    file_id BIGINT NOT NULL,
    part_no INT NOT NULL,
    chunk_offset BIGINT NOT NULL,
    size BIGINT NOT NULL,
    sha256 CHAR(64) NOT NULL,
    object_key VARCHAR(620) NOT NULL,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE (file_id, part_no)
);

CREATE TABLE IF NOT EXISTS t_nm_shell_session (
    id BIGINT NOT NULL AUTO_INCREMENT,
    session_uid VARCHAR(64) NOT NULL,
    node_id BIGINT NOT NULL,
    agent_session_id VARCHAR(128) NOT NULL,
    cols INT NOT NULL DEFAULT 120,
    terminal_rows INT NOT NULL DEFAULT 32,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    create_by VARCHAR(64),
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    last_active_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    close_time DATETIME(3),
    PRIMARY KEY (id),
    UNIQUE (session_uid)
);

CREATE TABLE IF NOT EXISTS t_nm_setting (
    setting_key VARCHAR(128) NOT NULL,
    setting_value TEXT,
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (setting_key)
);

CREATE TABLE IF NOT EXISTS t_nm_node_credential (
    id BIGINT NOT NULL AUTO_INCREMENT,
    node_id BIGINT NOT NULL,
    key_id VARCHAR(64) NOT NULL,
    seed_base64 VARCHAR(256) NOT NULL,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE (node_id),
    UNIQUE (key_id)
);

CREATE INDEX idx_nm_node_group ON t_nm_node (group_id);
CREATE INDEX idx_nm_node_status ON t_nm_node (status);
CREATE INDEX idx_nm_task_status ON t_nm_task (status);
CREATE INDEX idx_nm_task_create ON t_nm_task (create_time);
CREATE INDEX idx_nm_task_record ON t_nm_task (record_type, create_time);
CREATE INDEX idx_nm_task_due ON t_nm_task (record_type, status, next_run_time);
CREATE INDEX idx_nm_task_file ON t_nm_task (file_id);
CREATE INDEX idx_nm_task_target_task ON t_nm_task_target (task_id);
CREATE INDEX idx_nm_task_event_task ON t_nm_task_event (task_id, id);
CREATE INDEX idx_nm_file_part_file ON t_nm_file_part (file_id);
CREATE INDEX idx_nm_file_owner ON t_nm_file (owner_task_uid);
CREATE INDEX idx_nm_shell_status ON t_nm_shell_session (status);
