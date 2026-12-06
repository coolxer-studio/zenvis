package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskEventView;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskFileView;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class TaskRepository {

    private static final String TASK_COLUMNS = "t.id, t.task_uid, t.name, t.task_type, t.status, "
            + "t.record_type, t.schedule_mode, t.scheduled_time, t.trigger_type, t.payload_json, "
            + "t.total_targets, t.success_targets, t.failed_targets, t.create_by, t.retry_of_task_id, "
            + "t.cron_expr, t.schedule_enabled, t.next_run_time, t.last_run_time, t.last_run_status, "
            + "t.schedule_run_of_task_id, t.file_id, t.create_time, t.start_time, t.finish_time, "
            + "f.file_uid AS f_file_uid, f.file_name AS f_file_name, f.size AS f_file_size, "
            + "f.status AS f_file_status, f.create_time AS f_file_create_time";

    private static final String TASK_FROM = " FROM t_nm_task t "
            + "LEFT JOIN t_nm_file f ON f.id = t.file_id ";

    private final NamedParameterJdbcTemplate jdbc;

    public TaskRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long createDefinition(String name, String taskType, Map<String, Object> payload,
                                 String scheduleMode, Instant scheduledTime, String cronExpr,
                                 boolean enabled, String createBy, int totalTargets, Long fileId) {
        KeyHolder holder = new GeneratedKeyHolder();
        boolean once = "ONCE".equals(scheduleMode);
        String status = once ? "SCHEDULED" : (enabled ? "ENABLED" : "DISABLED");
        Timestamp due = once ? Timestamp.from(scheduledTime) : null;
        try {
            jdbc.update("INSERT INTO t_nm_task (task_uid, name, task_type, status, record_type, "
                            + "schedule_mode, scheduled_time, payload_json, total_targets, success_targets, "
                            + "failed_targets, create_by, cron_expr, schedule_enabled, next_run_time, file_id, "
                            + "create_time) VALUES (:uid, :name, :type, :status, 'DEFINITION', :scheduleMode, "
                            + ":scheduledTime, :payload, :total, 0, 0, :createBy, :cron, :enabled, :next, :fileId, "
                            + "UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("uid", UUID.randomUUID().toString())
                            .addValue("name", name)
                            .addValue("type", taskType)
                            .addValue("status", status)
                            .addValue("scheduleMode", scheduleMode)
                            .addValue("scheduledTime", due)
                            .addValue("payload", JsonSupport.write(payload))
                            .addValue("total", totalTargets)
                            .addValue("createBy", createBy)
                            .addValue("cron", cronExpr)
                            .addValue("enabled", enabled || once)
                            .addValue("next", due)
                            .addValue("fileId", fileId),
                    holder, new String[]{"id"});
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
        return holder.getKey() == null ? 0 : holder.getKey().longValue();
    }

    public long createRun(String name, String taskType, Map<String, Object> payload,
                          String createBy, Long retryOfTaskId, Long definitionId, int totalTargets,
                          String triggerType, Long fileId) {
        KeyHolder holder = new GeneratedKeyHolder();
        try {
            jdbc.update("INSERT INTO t_nm_task (task_uid, name, task_type, status, record_type, trigger_type, "
                            + "payload_json, total_targets, success_targets, failed_targets, create_by, "
                            + "retry_of_task_id, schedule_run_of_task_id, file_id, create_time) VALUES "
                            + "(:uid, :name, :type, 'PENDING', 'RUN', :triggerType, :payload, :total, 0, 0, "
                            + ":createBy, :retryOf, :definitionId, :fileId, UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("uid", UUID.randomUUID().toString())
                            .addValue("name", name)
                            .addValue("type", taskType)
                            .addValue("triggerType", triggerType)
                            .addValue("payload", JsonSupport.write(payload))
                            .addValue("total", totalTargets)
                            .addValue("createBy", createBy)
                            .addValue("retryOf", retryOfTaskId)
                            .addValue("definitionId", definitionId)
                            .addValue("fileId", fileId),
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

    public List<TaskView> list(String recordType, String status, String taskType, String keyword,
                               int page, int perPage) {
        int safePage = Math.max(1, page);
        int safePerPage = Math.max(1, Math.min(200, perPage));
        String where = " WHERE t.record_type = :recordType "
                + "AND (:status IS NULL OR t.status = :status) "
                + "AND (:taskType IS NULL OR t.task_type = :taskType) "
                + "AND (:keyword IS NULL OR t.name LIKE :keyword OR t.task_uid LIKE :keyword)";
        MapSqlParameterSource params = filterParams(recordType, status, taskType, keyword)
                .addValue("limit", safePerPage)
                .addValue("offset", (safePage - 1) * safePerPage);
        try {
            return jdbc.query("SELECT " + TASK_COLUMNS + TASK_FROM + where
                            + " ORDER BY t.create_time DESC, t.id DESC LIMIT :limit OFFSET :offset",
                    params, (rs, rowNum) -> mapTask(rs, List.of(), List.of()));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public long count(String recordType, String status, String taskType, String keyword) {
        String where = " WHERE t.record_type = :recordType "
                + "AND (:status IS NULL OR t.status = :status) "
                + "AND (:taskType IS NULL OR t.task_type = :taskType) "
                + "AND (:keyword IS NULL OR t.name LIKE :keyword OR t.task_uid LIKE :keyword)";
        try {
            Long value = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_task t" + where,
                    filterParams(recordType, status, taskType, keyword), Long.class);
            return value == null ? 0 : value;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public TaskView find(long id) {
        try {
            List<TaskView> rows = jdbc.query("SELECT " + TASK_COLUMNS + TASK_FROM + " WHERE t.id = :id",
                    new MapSqlParameterSource("id", id),
                    (rs, rowNum) -> mapTask(rs, targets(id), events(id)));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public List<ScheduleTask> dueSchedules(Instant before) {
        try {
            return jdbc.query("SELECT id, name, task_type, payload_json, schedule_mode, cron_expr, file_id "
                            + "FROM t_nm_task WHERE record_type = 'DEFINITION' "
                            + "AND status IN ('ENABLED','SCHEDULED') AND next_run_time IS NOT NULL "
                            + "AND next_run_time <= :before ORDER BY next_run_time",
                    new MapSqlParameterSource("before", Timestamp.from(before)),
                    (rs, rowNum) -> new ScheduleTask(rs.getLong("id"), rs.getString("name"),
                            rs.getString("task_type"), JsonSupport.readMap(rs.getString("payload_json")),
                            rs.getString("schedule_mode"), rs.getString("cron_expr"),
                            (Long) rs.getObject("file_id")));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public void setNextRun(long taskId, Instant nextRun) {
        try {
            jdbc.update("UPDATE t_nm_task SET next_run_time = :next, update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                    new MapSqlParameterSource("id", taskId)
                            .addValue("next", nextRun == null ? null : Timestamp.from(nextRun)));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public void toggleSchedule(long taskId, boolean enabled) {
        update("UPDATE t_nm_task SET schedule_enabled = :enabled, status = :status, "
                        + "update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                Map.of("id", taskId, "enabled", enabled, "status", enabled ? "ENABLED" : "DISABLED"));
    }

    public void markScheduleRan(long taskId, Instant nextRun) {
        try {
            jdbc.update("UPDATE t_nm_task SET last_run_time = UTC_TIMESTAMP(3), "
                            + "next_run_time = :next, update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                    new MapSqlParameterSource("id", taskId)
                            .addValue("next", nextRun == null ? null : Timestamp.from(nextRun)));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public void markOnceScheduleRan(long taskId) {
        update("UPDATE t_nm_task SET last_run_time = UTC_TIMESTAMP(3), next_run_time = NULL, "
                        + "schedule_enabled = 0, status = 'COMPLETED', update_time = UTC_TIMESTAMP(3) "
                        + "WHERE id = :id",
                Map.of("id", taskId));
    }

    public void markLastRunStatus(long taskId, String lastRunStatus) {
        update("UPDATE t_nm_task SET last_run_status = :status, update_time = UTC_TIMESTAMP(3) "
                + "WHERE id = :id", Map.of("id", taskId, "status", lastRunStatus));
    }

    public List<TaskTargetView> targets(long taskId) {
        try {
            return jdbc.query("SELECT id, node_id, node_uid, node_name, status, agent_job_id, error_summary, "
                            + "result_json, progress_percent, started_at, finished_at "
                            + "FROM t_nm_task_target WHERE task_id = :taskId ORDER BY id",
                    new MapSqlParameterSource("taskId", taskId),
                    (rs, rowNum) -> {
                        Timestamp started = rs.getTimestamp("started_at");
                        Timestamp finished = rs.getTimestamp("finished_at");
                        Long duration = started == null || finished == null
                                ? null : Math.max(0, Duration.between(started.toInstant(),
                                finished.toInstant()).toMillis());
                        return new TaskTargetView(
                                rs.getLong("id"),
                                rs.getLong("node_id"),
                                rs.getString("node_uid"),
                                rs.getString("node_name"),
                                rs.getString("status"),
                                rs.getString("agent_job_id"),
                                rs.getString("error_summary"),
                                JsonSupport.readMap(rs.getString("result_json")),
                                TimeSupport.iso(rs, "started_at"),
                                TimeSupport.iso(rs, "finished_at"),
                                rs.getInt("progress_percent"),
                                duration);
                    });
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public List<TaskEventView> events(long taskId) {
        try {
            return jdbc.query("SELECT e.id, e.target_id, tt.node_name, e.event_type, e.message, "
                            + "e.detail_json, e.create_time FROM t_nm_task_event e "
                            + "LEFT JOIN t_nm_task_target tt ON tt.id = e.target_id "
                            + "WHERE e.task_id = :taskId ORDER BY e.id",
                    new MapSqlParameterSource("taskId", taskId),
                    (rs, rowNum) -> new TaskEventView(
                            rs.getLong("id"),
                            (Long) rs.getObject("target_id"),
                            rs.getString("node_name"),
                            rs.getString("event_type"),
                            rs.getString("message"),
                            JsonSupport.readMap(rs.getString("detail_json")),
                            TimeSupport.iso(rs, "create_time")));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public void createEvent(long taskId, Long targetId, String eventType, String message,
                            Map<String, Object> detail) {
        try {
            jdbc.update("INSERT INTO t_nm_task_event (task_id, target_id, event_type, message, detail_json, "
                            + "create_time) VALUES (:taskId, :targetId, :eventType, :message, :detail, "
                            + "UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("taskId", taskId)
                            .addValue("targetId", targetId)
                            .addValue("eventType", eventType)
                            .addValue("message", trim(message, 1000))
                            .addValue("detail", detail == null ? null : JsonSupport.write(detail)));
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
        update("UPDATE t_nm_task_target SET status = 'RUNNING', progress_percent = 0, "
                        + "started_at = COALESCE(started_at, UTC_TIMESTAMP(3)) WHERE id = :id",
                Map.of("id", targetId));
    }

    public void updateTargetJob(long targetId, String agentJobId) {
        update("UPDATE t_nm_task_target SET agent_job_id = :jobId WHERE id = :id",
                Map.of("id", targetId, "jobId", agentJobId));
    }

    public void updateTargetProgress(long targetId, int progressPercent) {
        update("UPDATE t_nm_task_target SET progress_percent = :progress WHERE id = :id",
                Map.of("id", targetId, "progress", Math.max(0, Math.min(100, progressPercent))));
    }

    public void updateTarget(long targetId, String status, String error, String resultJson) {
        try {
            jdbc.update("UPDATE t_nm_task_target SET status = :status, error_summary = :error, "
                            + "result_json = :result, progress_percent = CASE WHEN :status = 'SUCCESS' "
                            + "THEN 100 ELSE progress_percent END, finished_at = UTC_TIMESTAMP(3) "
                            + "WHERE id = :id",
                    new MapSqlParameterSource()
                            .addValue("id", targetId)
                            .addValue("status", status)
                            .addValue("error", trim(error, 1000))
                            .addValue("result", resultJson));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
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

    public long activeRunCount(long definitionId) {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_task WHERE record_type = 'RUN' "
                        + "AND schedule_run_of_task_id = :definitionId AND status IN ('PENDING','RUNNING')",
                new MapSqlParameterSource("definitionId", definitionId), Long.class);
        return value == null ? 0 : value;
    }

    public void deleteRun(long runId) {
        try {
            jdbc.update("DELETE FROM t_nm_task_event WHERE task_id = :id", new MapSqlParameterSource("id", runId));
            jdbc.update("DELETE FROM t_nm_task_target WHERE task_id = :id", new MapSqlParameterSource("id", runId));
            jdbc.update("DELETE FROM t_nm_task WHERE id = :id AND record_type = 'RUN'",
                    new MapSqlParameterSource("id", runId));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public void deleteDefinitionCascade(long definitionId) {
        try {
            jdbc.update("DELETE FROM t_nm_task_event WHERE task_id IN "
                            + "(SELECT id FROM t_nm_task WHERE id = :id OR schedule_run_of_task_id = :id)",
                    new MapSqlParameterSource("id", definitionId));
            jdbc.update("DELETE FROM t_nm_task_target WHERE task_id IN "
                            + "(SELECT id FROM t_nm_task WHERE id = :id OR schedule_run_of_task_id = :id)",
                    new MapSqlParameterSource("id", definitionId));
            jdbc.update("DELETE FROM t_nm_task WHERE record_type = 'RUN' AND schedule_run_of_task_id = :id",
                    new MapSqlParameterSource("id", definitionId));
            jdbc.update("DELETE FROM t_nm_task WHERE id = :id AND record_type = 'DEFINITION'",
                    new MapSqlParameterSource("id", definitionId));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    public long runningCount() {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_task "
                        + "WHERE record_type = 'RUN' AND status IN ('PENDING','RUNNING')",
                new MapSqlParameterSource(), Long.class);
        return value == null ? 0 : value;
    }

    public long failedCount() {
        Long value = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_nm_task WHERE record_type = 'RUN' "
                        + "AND status IN ('FAILED','PARTIAL_SUCCESS')",
                new MapSqlParameterSource(), Long.class);
        return value == null ? 0 : value;
    }

    private MapSqlParameterSource filterParams(String recordType, String status, String taskType,
                                              String keyword) {
        return new MapSqlParameterSource()
                .addValue("recordType", recordType)
                .addValue("status", blankToNull(status))
                .addValue("taskType", blankToNull(taskType))
                .addValue("keyword", keyword == null || keyword.isBlank()
                        ? null : "%" + keyword.trim() + "%");
    }

    private void update(String sql, Map<String, Object> params) {
        try {
            jdbc.update(sql, new MapSqlParameterSource(params));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("任务数据库当前不可用");
        }
    }

    private TaskView mapTask(ResultSet rs, List<TaskTargetView> targets,
                             List<TaskEventView> events) throws SQLException {
        TaskFileView file = null;
        Long fileId = (Long) rs.getObject("file_id");
        if (fileId != null) {
            file = new TaskFileView(fileId, rs.getString("f_file_uid"), rs.getString("f_file_name"),
                    rs.getLong("f_file_size"), rs.getString("f_file_status"),
                    TimeSupport.iso(rs, "f_file_create_time"));
        }
        Timestamp start = rs.getTimestamp("start_time");
        Timestamp finish = rs.getTimestamp("finish_time");
        Long duration = start == null || finish == null ? null
                : Math.max(0, Duration.between(start.toInstant(), finish.toInstant()).toMillis());
        Long definitionId = (Long) rs.getObject("schedule_run_of_task_id");
        return new TaskView(
                rs.getLong("id"),
                rs.getString("task_uid"),
                rs.getString("name"),
                rs.getString("task_type"),
                rs.getString("status"),
                rs.getString("record_type"),
                rs.getString("schedule_mode"),
                TimeSupport.iso(rs, "scheduled_time"),
                rs.getString("trigger_type"),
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
                definitionId,
                definitionId,
                fileId,
                file,
                TimeSupport.iso(rs, "create_time"),
                TimeSupport.iso(rs, "start_time"),
                TimeSupport.iso(rs, "finish_time"),
                duration,
                new ArrayList<>(targets),
                new ArrayList<>(events));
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
                               String scheduleMode, String cronExpr, Long fileId) {
    }
}
