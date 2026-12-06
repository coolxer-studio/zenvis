-- Denoise 1.0.0 干净基线：仅包含运行与配置所需六张 MySQL 表。

CREATE TABLE IF NOT EXISTS t_denoise_rule (
    id BIGINT NOT NULL AUTO_INCREMENT,
    stage VARCHAR(16) NOT NULL,
    rule_type VARCHAR(32) NOT NULL,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(1000) NULL,
    conditions LONGTEXT NOT NULL,
    rule_config LONGTEXT NULL,
    priority INT NOT NULL DEFAULT 100,
    window_seconds INT NULL,
    group_by VARCHAR(512) NULL,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    permanent TINYINT(1) NOT NULL DEFAULT 1,
    expires_at DATETIME(3) NULL,
    revoked_by VARCHAR(128) NULL,
    revoked_at DATETIME(3) NULL,
    action VARCHAR(32) NOT NULL,
    deleted TINYINT(1) NOT NULL DEFAULT 0,
    created_by VARCHAR(128) NOT NULL,
    updated_by VARCHAR(128) NOT NULL,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_denoise_rule_order (stage, rule_type, deleted, enabled, priority, id),
    KEY idx_denoise_rule_updated (update_time),
    KEY idx_denoise_rule_lifecycle
        (stage, deleted, enabled, revoked_at, permanent, expires_at, priority, id)
);

CREATE TABLE IF NOT EXISTS t_denoise_score_profile (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(1000) NULL,
    active TINYINT(1) NOT NULL DEFAULT 0,
    weights LONGTEXT NOT NULL,
    mappings LONGTEXT NOT NULL,
    thresholds LONGTEXT NOT NULL,
    created_by VARCHAR(128) NOT NULL,
    updated_by VARCHAR(128) NOT NULL,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_denoise_score_profile_active (active, update_time)
);

CREATE TABLE IF NOT EXISTS t_denoise_run (
    run_id VARCHAR(64) NOT NULL,
    mode VARCHAR(16) NOT NULL,
    scheduled_for DATETIME(3) NULL,
    status VARCHAR(16) NOT NULL,
    range_from DATETIME(3) NULL,
    range_to DATETIME(3) NULL,
    scanned_events BIGINT NOT NULL DEFAULT 0,
    suppressed_events BIGINT NOT NULL DEFAULT 0,
    kept_events BIGINT NOT NULL DEFAULT 0,
    merged_clusters BIGINT NOT NULL DEFAULT 0,
    merged_events BIGINT NOT NULL DEFAULT 0,
    error_message TEXT NULL,
    operator VARCHAR(128) NOT NULL,
    started_at DATETIME(3) NOT NULL,
    finished_at DATETIME(3) NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (run_id),
    UNIQUE KEY uk_denoise_run_scheduled_for (scheduled_for),
    KEY idx_denoise_run_started (started_at),
    KEY idx_denoise_run_status (status, started_at)
);

CREATE TABLE IF NOT EXISTS t_denoise_schedule (
    id TINYINT NOT NULL,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    cron_expression VARCHAR(128) NOT NULL,
    start_offset_days INT NOT NULL DEFAULT 1,
    start_offset_hours INT NOT NULL DEFAULT 0,
    end_offset_days INT NOT NULL DEFAULT 0,
    end_offset_hours INT NOT NULL DEFAULT 0,
    updated_by VARCHAR(128) NOT NULL,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS t_denoise_worker_lease (
    id TINYINT NOT NULL,
    owner VARCHAR(128) NULL,
    expires_at DATETIME(3) NULL,
    heartbeat_at DATETIME(3) NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS t_denoise_audit (
    id BIGINT NOT NULL AUTO_INCREMENT,
    action VARCHAR(64) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id VARCHAR(128) NOT NULL DEFAULT '',
    operator_id VARCHAR(128) NOT NULL,
    operator_name VARCHAR(128) NULL,
    source VARCHAR(16) NOT NULL,
    before_json LONGTEXT NULL,
    after_json LONGTEXT NULL,
    detail VARCHAR(1000) NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_denoise_audit_time (create_time),
    KEY idx_denoise_audit_target (target_type, target_id, create_time)
);

INSERT INTO t_denoise_worker_lease (id, owner, expires_at, heartbeat_at, updated_at)
VALUES (1, NULL, NULL, NULL, UTC_TIMESTAMP(3))
ON DUPLICATE KEY UPDATE id = id;

INSERT INTO t_denoise_schedule (
    id, enabled, cron_expression, start_offset_days, start_offset_hours,
    end_offset_days, end_offset_hours, updated_by, create_time, update_time
)
VALUES (
    1, 1, '10 0 * * *', 1, 0, 0, 0, 'system', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
)
ON DUPLICATE KEY UPDATE id = id;

INSERT INTO t_denoise_score_profile (
    name, description, active, weights, mappings, thresholds,
    created_by, updated_by, create_time, update_time
)
SELECT
    '默认评分 Profile',
    '六维 100 分默认权重、枚举映射和 P0-P3 阈值；修改后从下一次运行生效。',
    1,
    '{"severity":30,"confidence":20,"asset_criticality":15,"attack_stage":15,"frequency":10,"breadth":10}',
    '{"confidence_default":0.5,"severity":{"CRITICAL":30,"HIGH":24,"MEDIUM":15,"LOW":6,"INFO":0,"UNKNOWN":8},"asset_criticality":{"CRITICAL":15,"HIGH":12,"MEDIUM":8,"LOW":3,"UNKNOWN":5},"attack_stage":{"INITIAL_ACCESS":15,"CREDENTIAL_ACCESS":15,"EXFILTRATION":15,"IMPACT":15,"EXECUTION":14,"PRIVILEGE_ESCALATION":14,"LATERAL_MOVEMENT":14,"COMMAND_AND_CONTROL":14,"PERSISTENCE":13,"DEFENSE_EVASION":10,"COLLECTION":10,"DISCOVERY":8,"RECON":5,"UNKNOWN":3},"frequency":[{"min":1,"max":1,"score":0},{"min":2,"max":4,"score":3},{"min":5,"max":19,"score":6},{"min":20,"max":99,"score":8},{"min":100,"max":null,"score":10}],"breadth":[{"min":1,"max":1,"score":0},{"min":2,"max":4,"score":3},{"min":5,"max":9,"score":6},{"min":10,"max":19,"score":8},{"min":20,"max":null,"score":10}]}',
    '{"p0":85,"p1":70,"p2":50}',
    'system',
    'system',
    UTC_TIMESTAMP(3),
    UTC_TIMESTAMP(3)
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM t_denoise_score_profile);

INSERT INTO t_denoise_rule (
    stage, rule_type, name, description, conditions, rule_config, priority,
    window_seconds, group_by, enabled, permanent, expires_at, revoked_by,
    revoked_at, action, deleted, created_by, updated_by, create_time, update_time
)
SELECT
    'DYNAMIC', 'TIME_WINDOW_GROUP', '默认-专题任务事件按规则与流合并',
    '同一小时内相同规则、相同源/目的地址的专题任务事件合并为一个结果，保留成员明细。',
    '{"logic":"AND","conditions":[{"field":"category","op":"equal","value":"topic_event"}]}',
    NULL, 10, 3600, 'rule_id,src_ip,dst_ip', 1, 1, NULL, NULL, NULL,
    'MERGE', 0, 'system', 'system', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM t_denoise_rule WHERE deleted = 0 AND name = '默认-专题任务事件按规则与流合并'
);

INSERT INTO t_denoise_rule (
    stage, rule_type, name, description, conditions, rule_config, priority,
    window_seconds, group_by, enabled, permanent, expires_at, revoked_by,
    revoked_at, action, deleted, created_by, updated_by, create_time, update_time
)
SELECT
    'DYNAMIC', 'TIME_WINDOW_GROUP', '默认-同源同目标威胁告警合并',
    '5 分钟内同一源到同一目的的低/中危威胁告警合并；HIGH 与恶意软件事件保持独立结果。',
    '{"logic":"AND","conditions":[{"field":"category","op":"equal","value":"network_threat"},{"field":"severity","op":"in","value":["LOW","MEDIUM"]}]}',
    NULL, 20, 300, 'src_ip,dst_ip', 1, 1, NULL, NULL, NULL,
    'MERGE', 0, 'system', 'system', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM t_denoise_rule WHERE deleted = 0 AND name = '默认-同源同目标威胁告警合并'
);

INSERT INTO t_denoise_rule (
    stage, rule_type, name, description, conditions, rule_config, priority,
    window_seconds, group_by, enabled, permanent, expires_at, revoked_by,
    revoked_at, action, deleted, created_by, updated_by, create_time, update_time
)
SELECT
    'DYNAMIC', 'EXACT_DUPLICATE', '默认-完全重复告警去重',
    '10 分钟内除 event_uid 和接入时间外完全一致的告警按事件指纹去重。',
    '{"logic":"AND","conditions":[{"field":"event_uid","op":"exists","value":true}]}',
    NULL, 50, 600, NULL, 1, 1, NULL, NULL, NULL,
    'MERGE', 0, 'system', 'system', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM t_denoise_rule WHERE deleted = 0 AND name = '默认-完全重复告警去重'
);

INSERT INTO t_denoise_rule (
    stage, rule_type, name, description, conditions, rule_config, priority,
    window_seconds, group_by, enabled, permanent, expires_at, revoked_by,
    revoked_at, action, deleted, created_by, updated_by, create_time, update_time
)
SELECT
    'STATIC', 'WHITELIST_CUSTOM', '默认-内网低危成功事件白名单',
    '仅当来源为 RFC1918 内网地址、严重度为 LOW/INFO 且结果为 success 时抑制；HIGH/CRITICAL 仍进入后续合并与评分。',
    '{"logic":"AND","conditions":[{"field":"src_ip","op":"cidr","value":["10.0.0.0/8","172.16.0.0/12","192.168.0.0/16"]},{"field":"severity","op":"in","value":["LOW","INFO"]},{"field":"outcome","op":"equal","value":"success","ignore_case":true}]}',
    NULL, 100, NULL, NULL, 1, 1, NULL, NULL, NULL,
    'SUPPRESS', 0, 'system', 'system', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM t_denoise_rule WHERE deleted = 0 AND name = '默认-内网低危成功事件白名单'
);

INSERT INTO t_denoise_rule (
    stage, rule_type, name, description, conditions, rule_config, priority,
    window_seconds, group_by, enabled, permanent, expires_at, revoked_by,
    revoked_at, action, deleted, created_by, updated_by, create_time, update_time
)
SELECT
    'STATIC', 'WHITELIST_CUSTOM', '默认-本地回环低危事件白名单',
    '仅抑制来自本机回环地址的 LOW/INFO 事件，用于过滤本地健康检查和自检流量。',
    '{"logic":"AND","conditions":[{"field":"src_ip","op":"cidr","value":"127.0.0.0/8"},{"field":"severity","op":"in","value":["LOW","INFO"]}]}',
    NULL, 110, NULL, NULL, 1, 1, NULL, NULL, NULL,
    'SUPPRESS', 0, 'system', 'system', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM t_denoise_rule WHERE deleted = 0 AND name = '默认-本地回环低危事件白名单'
);

INSERT INTO t_denoise_rule (
    stage, rule_type, name, description, conditions, rule_config, priority,
    window_seconds, group_by, enabled, permanent, expires_at, revoked_by,
    revoked_at, action, deleted, created_by, updated_by, create_time, update_time
)
SELECT
    'STATIC', 'WHITELIST_RULE',
    '默认-BTW 0001 规则 CS038501010500000000000100033068 误报白名单',
    'BTW 0001 受控事件中 rule_id=CS038501010500000000000100033068 的规则已确认误报，静态层抑制；原始事件仍保留。',
    '{"logic":"AND","conditions":[{"field":"rule_id","op":"in","value":["CS038501010500000000000100033068"]}]}',
    '{"field":"rule_id","values":["CS038501010500000000000100033068"],"ignore_case":false,"match":"in"}',
    95, NULL, NULL, 1, 1, NULL, NULL, NULL,
    'SUPPRESS', 0, 'system', 'system', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM t_denoise_rule
    WHERE deleted = 0
      AND name = '默认-BTW 0001 规则 CS038501010500000000000100033068 误报白名单'
);

INSERT INTO t_denoise_rule (
    stage, rule_type, name, description, conditions, rule_config, priority,
    window_seconds, group_by, enabled, permanent, expires_at, revoked_by,
    revoked_at, action, deleted, created_by, updated_by, create_time, update_time
)
SELECT
    'STATIC', 'WHITELIST_IP',
    '默认-测试靶机 IP 白名单',
    '靶机1 211.139.3.172、靶机2 117.187.9.94 为已知考核测试靶机，源或目的 IP 命中任一地址即静态抑制；原始事件仍保留。',
    '{"logic":"OR","conditions":[{"field":"src_ip","op":"cidr","value":["211.139.3.172/32","117.187.9.94/32"]},{"field":"dst_ip","op":"cidr","value":["211.139.3.172/32","117.187.9.94/32"]}]}',
    '{"values":["211.139.3.172/32","117.187.9.94/32"],"ignore_case":false,"direction":"either"}',
    90, NULL, NULL, 1, 1, NULL, NULL, NULL,
    'SUPPRESS', 0, 'system', 'system', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM t_denoise_rule
    WHERE deleted = 0
      AND name = '默认-考核测试靶机 IP 白名单'
);
