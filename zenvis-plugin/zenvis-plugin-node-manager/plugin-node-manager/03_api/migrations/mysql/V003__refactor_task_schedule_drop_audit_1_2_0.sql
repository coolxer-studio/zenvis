ALTER TABLE t_nm_task ADD COLUMN cron_expr VARCHAR(128);
ALTER TABLE t_nm_task ADD COLUMN schedule_enabled TINYINT(1) NOT NULL DEFAULT 0;
ALTER TABLE t_nm_task ADD COLUMN next_run_time DATETIME(3);
ALTER TABLE t_nm_task ADD COLUMN last_run_time DATETIME(3);
ALTER TABLE t_nm_task ADD COLUMN last_run_status VARCHAR(24);
ALTER TABLE t_nm_task ADD COLUMN schedule_run_of_task_id BIGINT;

DROP INDEX idx_nm_audit_create ON t_nm_audit;
DROP TABLE IF EXISTS t_nm_audit;
