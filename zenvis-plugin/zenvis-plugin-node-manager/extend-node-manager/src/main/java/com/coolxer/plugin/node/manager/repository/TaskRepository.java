package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskTargetView;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskView;
import com.coolxer.plugin.node.manager.util.JsonSupport;
import com.coolxer.plugin.node.manager.util.TimeSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class TaskRepository {

    private static final String TASK_COLUMNS = "id, task_uid, name, task_type, status, payload_json, "
            + "total_targets, success_targets, failed_targets, create_by, retry_of_task_id, "
            + "cron_expr, schedule_enabled, next_run_time, last_run_time, last_run_status, "
            + "schedule_run_of_task_id, create_time, start_time, finish_time";

    private final NamedParameterJdbcTemplate jdbc;

    public TaskRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long createSchedule(String name, String taskType, Map<String, Object> payload,
                               String cronExpr, boolean enabled, String createBy, int totalTargets) {
        KeyHolder holder = new GeneratedKeyHolder();
        try {
            jdbc.update("INSERT INTO t_nm_task (task_uid, name, task_type, status, payload_json, "
                            + "total_targets, success_targets, failed_targets, create_by, cron_expr, "
                            + "schedule_enabled, create_time) VALUES (:uid, :name, :type, :status, :payload, "
                            + ":total, 0, 0, :createBy, :cron, :enabled, UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("uid", UUID.randomUUID().toString())
                            .addValue("name", name)
                            .addValue("type", taskType)
                            .addValue("status", enabled ? "ENABLED" : "DISABLED")
                            .addValue("payload", JsonSupport.write(payload))
                            .addValue("total", totalTargets)
                            .addValue("createBy", createBy)
                            .addValue("cron", cronExpr)
                            .addValue("enabled", enabled),
                    holder, new String[]{"id"});
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
        return holder.getKey() == null ? 0 : holder.getKey().longValue();
    }

    public long createRun(String name, String taskType, Map<String, Object> payload,
                          String createBy, Long retryOfTaskId, Long scheduleRunOf, int totalTargets) {
        KeyHolder holder = new GeneratedKeyHolder();
        try {
            jdbc.update("INSERT INTO t_nm_task (task_uid, name, task_type, status, payload_json, "
                            + "total_targets, success_targets, failed_targets, create_by, retry_of_task_id, "
                            + "schedule_run_of_task_id, create_time) VALUES (:uid, :name, :type, 'PENDING', "
                            + ":payload, :total, 0, 0, :createBy, :retryOf, :scheduleRunOf, UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("uid", UUID.randomUUID().toString())
                            .addValue("name", name)
                            .addValue("type", taskType)
                            .addValue("payload", JsonSupport.write(payload))
                            .addValue("total", totalTargets)
                            .addValue("createBy", createBy)
                            .addValue("retryOf", retryOfTaskId)
                            .addValue("scheduleRunOf", scheduleRunOf),
                    holder, new String[]{"id"});
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
        return holder.getKey() == null ? 0 : holder.getKey().longValue();
    }

    public void createTargets(long taskId, List<TargetSeed> targets) {
        for (TargetSeed target : targets) {
            try {
                jdbc.update("INSERT INTO t_nm_task_target (task_id, node_id, node_uid, node_name, status) "
                                + "VALUES (:taskId, :nodeId, :nodeUid, :nodeName, 'PENDING')",
                        new MapSqlParameterSource()
                                .addValue("taskId", taskId)
                                .addValue("nodeId", target.nodeId())
                                .addValue("nodeUid", target.nodeUid())
                                .addValue("nodeName", target.nodeName()));
            } catch (DataAccessException exception) {
                throw ApiException.unavailable("任务数据库当前不可用");
            }
        }
    }

    public List<TaskView> list(String status, String taskType, String keyword, int page, int perPage) {
        int safePage = Math.max(1, page);
        int safePerPage = Math.max(1, Math.min(200, perPage));
        String where = " WHERE (:status IS NULL OR status = :status) "
                + "AND (:taskType IS NULL OR task_type = :taskType) "
                + "AND (:keyword IS NULL OR name LIKE :keyword OR task_uid LIKE :keyword)";
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("status", blankToNull(status))
                .addValue("taskType", blankToNull(taskType))
                .addValue("keyword", keyword == null || keyword.isBlank() ? null : "%" + keyword.trim() + "%")
                .addValue("limit", safePerPage)
                .addValue("offset", (safePage - 1) * safePerPage);
        try {
            return jdbc.query("SELECT " + TASK_COLUMNS + " FROM t_nm_task" + where
                            + " ORDER BY create_time DESC, id DESC LIMIT :limit OFFSET :offset",
                    params, (rs, rowNum) -> mapTask(rs, List.of()));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public long count(String status, String taskType, String keyword) {
        String where = " WHERE (:status IS NULL OR status = :status) "
                + "AND (:taskType IS NULL OR task_type = :taskType) "
                + "AND (:keyword IS NULL OR name LIKE :keyword OR task_uid LIKE :keyword)";
        try {
            Long value = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_task" + where,
                    new MapSqlParameterSource()
                            .addValue("status", blankToNull(status))
                            .addValue("taskType", blankToNull(taskType))
                            .addValue("keyword", keyword == null || keyword.isBlank()
                                    ? null : "%" + keyword.trim() + "%"),
                    Long.class);
            return value == null ? 0 : value;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public TaskView find(long id) {
        try {
            List<TaskView> rows = jdbc.query("SELECT " + TASK_COLUMNS + " FROM t_nm_task WHERE id = :id",
                    new MapSqlParameterSource("id", id),
                    (rs, rowNum) -> mapTask(rs, targets(id)));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public List<ScheduleTask> dueSchedules(Instant before) {
        try {
            return jdbc.query("SELECT id, name, task_type, payload_json, cron_expr "
                            + "FROM t_nm_task WHERE schedule_enabled = 1 AND status = 'ENABLED' "
                            + "AND next_run_time IS NOT NULL AND next_run_time <= :before ORDER BY next_run_time",
                    new MapSqlParameterSource("before", Timestamp.from(before)),
                    (rs, rowNum) -> new ScheduleTask(rs.getLong("id"), rs.getString("name"),
                            rs.getString("task_type"),
                            JsonSupport.readMap(rs.getString("payload_json")), rs.getString("cron_expr")));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public void setNextRun(long taskId, Instant nextRun) {
        update("UPDATE t_nm_task SET next_run_time = :next, update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                Map.of("id", taskId, "next", nextRun == null ? null : Timestamp.from(nextRun)));
    }

    public void toggleSchedule(long taskId, boolean enabled) {
        update("UPDATE t_nm_task SET schedule_enabled = :enabled, status = :status, "
                        + "update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                Map.of("id", taskId, "enabled", enabled, "status", enabled ? "ENABLED" : "DISABLED"));
    }

    public void markScheduleRan(long taskId, Instant nextRun) {
        update("UPDATE t_nm_task SET last_run_time = UTC_TIMESTAMP(3), "
                        + "next_run_time = :next, update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                Map.of("id", taskId, "next", nextRun == null ? null : Timestamp.from(nextRun)));
    }

    public void markLastRunStatus(long taskId, String lastRunStatus) {
        update("UPDATE t_nm_task SET last_run_status = :status, update_time = UTC_TIMESTAMP(3) "
                + "WHERE id = :id", Map.of("id", taskId, "status", lastRunStatus));
    }

    public List<TaskTargetView> targets(long taskId) {
        try {
            return jdbc.query("SELECT id, node_id, node_uid, node_name, status, agent_job_id, error_summary, "
                            + "result_json, started_at, finished_at FROM t_nm_task_target WHERE task_id = :taskId "
                            + "ORDER BY id",
                    new MapSqlParameterSource("taskId", taskId),
                    (rs, rowNum) -> new TaskTargetView(
                            rs.getLong("id"),
                            rs.getLong("node_id"),
                            rs.getString("node_uid"),
                            rs.getString("node_name"),
                            rs.getString("status"),
                            rs.getString("agent_job_id"),
                            rs.getString("error_summary"),
                            rs.getString("result_json"),
                            TimeSupport.iso(rs, "started_at"),
                            TimeSupport.iso(rs, "finished_at")));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public List<RetryTarget> retryTargets(long taskId) {
        try {
            return jdbc.query("SELECT tt.node_id, tt.node_uid, tt.node_name FROM t_nm_task_target tt "
                            + "JOIN t_nm_node n ON n.id = tt.node_id WHERE tt.task_id = :taskId "
                            + "AND tt.status IN ('FAILED','TIMEOUT','CANCELED','SKIPPED') AND n.enabled = 1",
                    new MapSqlParameterSource("taskId", taskId),
                    (rs, rowNum) -> new RetryTarget(rs.getLong("node_id"), rs.getString("node_uid"),
                            rs.getString("node_name")));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public void markRunning(long taskId) {
        update("UPDATE t_nm_task SET status = 'RUNNING', start_time = COALESCE(start_time, UTC_TIMESTAMP(3)) "
                + "WHERE id = :id", Map.of("id", taskId));
    }

    public void updateTargetRunning(long targetId) {
        update("UPDATE t_nm_task_target SET status = 'RUNNING', started_at = UTC_TIMESTAMP(3) WHERE id = :id",
                Map.of("id", targetId));
    }

    public void updateTargetJob(long targetId, String agentJobId) {
        update("UPDATE t_nm_task_target SET agent_job_id = :jobId WHERE id = :id",
                Map.of("id", targetId, "jobId", agentJobId));
    }

    public void updateTarget(long targetId, String status, String error, String resultJson) {
        jdbc.update("UPDATE t_nm_task_target SET status = :status, error_summary = :error, "
                        + "result_json = :result, finished_at = UTC_TIMESTAMP(3) WHERE id = :id",
                new MapSqlParameterSource()
                        .addValue("id", targetId)
                        .addValue("status", status)
                        .addValue("error", trim(error, 1000))
                        .addValue("result", trim(resultJson, 16000)));
    }

    public void finalizeTask(long taskId) {
        try {
            jdbc.update("UPDATE t_nm_task t SET "
                            + "success_targets = (SELECT COUNT(*) FROM t_nm_task_target x "
                            + "  WHERE x.task_id = t.id AND x.status = 'SUCCESS'), "
                            + "failed_targets = (SELECT COUNT(*) FROM t_nm_task_target x "
                            + "  WHERE x.task_id = t.id AND x.status IN "
                            + "  ('FAILED','TIMEOUT','CANCELED','SKIPPED')), "
                            + "status = CASE WHEN (SELECT COUNT(*) FROM t_nm_task_target x "
                            + "  WHERE x.task_id = t.id AND x.status IN ('PENDING','RUNNING','UPLOADING')) > 0 "
                            + "  THEN 'RUNNING' "
                            + "  WHEN (SELECT COUNT(*) FROM t_nm_task_target x "
                            + "  WHERE x.task_id = t.id AND x.status = 'CANCELED') = t.total_targets "
                            + "  THEN 'CANCELED' "
                            + "  WHEN (SELECT COUNT(*) FROM t_nm_task_target x "
                            + "  WHERE x.task_id = t.id AND x.status = 'SUCCESS') = 0 THEN 'FAILED' "
                            + "  WHEN (SELECT COUNT(*) FROM t_nm_task_target x "
                            + "  WHERE x.task_id = t.id AND x.status = 'SUCCESS') = t.total_targets THEN 'SUCCESS' "
                            + "  ELSE 'PARTIAL_SUCCESS' END, "
                            + "finish_time = CASE WHEN (SELECT COUNT(*) FROM t_nm_task_target x "
                            + "  WHERE x.task_id = t.id AND x.status IN ('PENDING','RUNNING','UPLOADING')) = 0 "
                            + "  THEN UTC_TIMESTAMP(3) ELSE finish_time END "
                            + "WHERE t.id = :id",
                    new MapSqlParameterSource("id", taskId));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public void cancelTask(long taskId) {
        try {
            jdbc.update("UPDATE t_nm_task_target SET status = 'CANCELED', error_summary = '任务已取消', "
                            + "finished_at = COALESCE(finished_at, UTC_TIMESTAMP(3)) "
                            + "WHERE task_id = :id AND status IN ('PENDING','UPLOADING')",
                    new MapSqlParameterSource("id", taskId));
            jdbc.update("UPDATE t_nm_task SET status = 'CANCELED', finish_time = UTC_TIMESTAMP(3) "
                    + "WHERE id = :id AND status IN ('PENDING','RUNNING')", new MapSqlParameterSource("id", taskId));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public long runningCount() {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_task WHERE status IN ('PENDING','RUNNING')",
                new MapSqlParameterSource(), Long.class);
        return value == null ? 0 : value;
    }

    public long failedCount() {
        Long value = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_nm_task WHERE status IN ('FAILED','PARTIAL_SUCCESS')",
                new MapSqlParameterSource(), Long.class);
        return value == null ? 0 : value;
    }

    public int cleanup(int retentionDays) {
        try {
            Instant cutoff = Instant.now().minusSeconds(retentionDays * 86400L);
            jdbc.update("DELETE FROM t_nm_task_target WHERE task_id IN "
                            + "(SELECT id FROM t_nm_task WHERE create_time < :cutoff AND status NOT IN "
                            + "('PENDING','RUNNING'))",
                    new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)));
            return jdbc.update("DELETE FROM t_nm_task WHERE create_time < :cutoff AND status NOT IN "
                            + "('PENDING','RUNNING')",
                    new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    private void update(String sql, Map<String, Object> params) {
        try {
            jdbc.update(sql, new MapSqlParameterSource(params));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    private TaskView mapTask(ResultSet rs, List<TaskTargetView> targets) throws SQLException {
        List<TaskTargetView> safeTargets = new ArrayList<>(targets);
        return new TaskView(
                rs.getLong("id"),
                rs.getString("task_uid"),
                rs.getString("name"),
                rs.getString("task_type"),
                rs.getString("status"),
                JsonSupport.readMap(rs.getString("payload_json")),
                rs.getInt("total_targets"),
                rs.getInt("success_targets"),
                rs.getInt("failed_targets"),
                rs.getString("create_by"),
                (Long) rs.getObject("retry_of_task_id"),
                rs.getString("cron_expr"),
                rs.getBoolean("schedule_enabled"),
                TimeSupport.iso(rs, "next_run_time"),
                TimeSupport.iso(rs, "last_run_time"),
                rs.getString("last_run_status"),
                (Long) rs.getObject("schedule_run_of_task_id"),
                TimeSupport.iso(rs, "create_time"),
                TimeSupport.iso(rs, "start_time"),
                TimeSupport.iso(rs, "finish_time"),
                safeTargets);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    public record TargetSeed(long nodeId, String nodeUid, String nodeName) {
    }

    public record RetryTarget(long nodeId, String nodeUid, String nodeName) {
    }

    public record ScheduleTask(long id, String name, String taskType, Map<String, Object> payload,
                               String cronExpr) {
    }
}
