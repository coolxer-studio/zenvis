package com.coolxer.plugin.denoise.repository;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.model.EngineModels.RunRecord;
import com.coolxer.plugin.denoise.util.TimeSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Component
public class RuntimeRepository {

    private static final String RUN_COLUMNS =
            "run_id, mode, scheduled_for, status, range_from, range_to, "
                    + "started_at, finished_at, "
                    + "scanned_events, suppressed_events, kept_events, merged_clusters, merged_events, "
                    + "error_message, operator, create_time";

    private final NamedParameterJdbcTemplate jdbc;

    public RuntimeRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void createRun(RunRecord run, Instant rangeFrom, Instant rangeTo, Instant scheduledFor) {
        try {
            jdbc.update(
                    "INSERT INTO t_denoise_run (run_id, mode, scheduled_for, status, range_from, range_to, "
                            + "scanned_events, suppressed_events, "
                            + "kept_events, merged_clusters, merged_events, operator, started_at, create_time) "
                            + "VALUES (:runId, :mode, :scheduledFor, :status, :rangeFrom, :rangeTo, "
                            + "0, 0, 0, 0, 0, :operator, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("runId", run.runId)
                            .addValue("mode", run.mode)
                            .addValue("scheduledFor", TimeSupport.mysqlUtc(scheduledFor))
                            .addValue("status", run.status)
                            .addValue("rangeFrom", TimeSupport.mysqlUtc(rangeFrom))
                            .addValue("rangeTo", TimeSupport.mysqlUtc(rangeTo))
                            .addValue("operator", run.operator));
        } catch (DuplicateKeyException exception) {
            throw ApiException.conflict("该定时时点已创建运行");
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("运行数据库当前不可用");
        }
    }

    public void finishRun(RunRecord run, String status, String errorMessage) {
        try {
            jdbc.update(
                    "UPDATE t_denoise_run SET status = :status, finished_at = UTC_TIMESTAMP(3), "
                            + "scanned_events = :scanned, suppressed_events = :suppressed, kept_events = :kept, "
                            + "merged_clusters = :clusters, merged_events = :merged, error_message = :error "
                            + "WHERE run_id = :runId",
                    new MapSqlParameterSource()
                            .addValue("runId", run.runId)
                            .addValue("status", status)
                            .addValue("scanned", run.scannedEvents)
                            .addValue("suppressed", run.suppressedEvents)
                            .addValue("kept", run.keptEvents)
                            .addValue("clusters", run.mergedClusters)
                            .addValue("merged", run.mergedEvents)
                            .addValue("error", trim(errorMessage, 4000)));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("运行数据库当前不可用");
        }
    }

    public RunRecord findRun(String runId) {
        try {
            List<RunRecord> rows = jdbc.query(
                    "SELECT " + RUN_COLUMNS + " FROM t_denoise_run WHERE run_id = :runId",
                    new MapSqlParameterSource("runId", runId),
                    (rs, rowNum) -> mapRun(rs));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("运行数据库当前不可用");
        }
    }

    public List<RunRecord> listRuns(Instant from, Instant to, String status, String mode, int limit, int offset) {
        try {
            String where = " WHERE started_at >= :from AND started_at <= :to"
                    + " AND (:status IS NULL OR status = :status)"
                    + " AND (:mode IS NULL OR mode = :mode)";
            return jdbc.query("SELECT " + RUN_COLUMNS + " FROM t_denoise_run" + where
                            + " ORDER BY started_at DESC, run_id DESC LIMIT :limit OFFSET :offset",
                    runParams(from, to, status, mode).addValue("limit", limit).addValue("offset", offset),
                    (rs, rowNum) -> mapRun(rs));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("运行数据库当前不可用");
        }
    }

    public long countRuns(Instant from, Instant to, String status, String mode) {
        try {
            String where = " WHERE started_at >= :from AND started_at <= :to"
                    + " AND (:status IS NULL OR status = :status)"
                    + " AND (:mode IS NULL OR mode = :mode)";
            Long value = jdbc.queryForObject("SELECT COUNT(*) FROM t_denoise_run" + where,
                    runParams(from, to, status, mode), Long.class);
            return value == null ? 0L : value;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("运行数据库当前不可用");
        }
    }

    public RunRecord latestRun() {
        try {
            List<RunRecord> rows = jdbc.query(
                    "SELECT " + RUN_COLUMNS + " FROM t_denoise_run ORDER BY started_at DESC LIMIT 1",
                    new MapSqlParameterSource(),
                    (rs, rowNum) -> mapRun(rs));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("运行数据库当前不可用");
        }
    }

    public RunRecord latestScheduledRun() {
        try {
            List<RunRecord> rows = jdbc.query(
                    "SELECT " + RUN_COLUMNS + " FROM t_denoise_run "
                            + "WHERE scheduled_for IS NOT NULL ORDER BY scheduled_for DESC LIMIT 1",
                    new MapSqlParameterSource(),
                    (rs, rowNum) -> mapRun(rs));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("运行数据库当前不可用");
        }
    }

    public RunRecord findScheduledRun(Instant scheduledFor) {
        if (scheduledFor == null) {
            return null;
        }
        try {
            List<RunRecord> rows = jdbc.query(
                    "SELECT " + RUN_COLUMNS + " FROM t_denoise_run WHERE scheduled_for = :scheduledFor",
                    new MapSqlParameterSource("scheduledFor", TimeSupport.mysqlUtc(scheduledFor)),
                    (rs, rowNum) -> mapRun(rs));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("运行数据库当前不可用");
        }
    }

    public void markStaleRunningInterrupted(Instant cutoff) {
        try {
            jdbc.update(
                    "UPDATE t_denoise_run SET status = 'INTERRUPTED', finished_at = UTC_TIMESTAMP(3), "
                            + "error_message = COALESCE(error_message, 'Worker lease 过期，运行已中断') "
                            + "WHERE status = 'RUNNING' AND started_at < :cutoff",
                    new MapSqlParameterSource("cutoff", TimeSupport.mysqlUtc(cutoff)));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("运行数据库当前不可用");
        }
    }

    public boolean tryAcquireLease(String owner, int seconds) {
        try {
            Instant expiresAt = Instant.now().plusSeconds(seconds);
            return jdbc.update(
                    "UPDATE t_denoise_worker_lease SET owner = :owner, expires_at = :expiresAt, "
                            + "heartbeat_at = UTC_TIMESTAMP(3), updated_at = UTC_TIMESTAMP(3) "
                            + "WHERE id = 1 AND (owner IS NULL OR owner = :owner "
                            + "OR expires_at IS NULL OR expires_at < UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("owner", owner)
                            .addValue("expiresAt", TimeSupport.mysqlUtc(expiresAt))) > 0;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("Worker lease 数据库当前不可用");
        }
    }

    public boolean renewLease(String owner, int seconds) {
        try {
            Instant expiresAt = Instant.now().plusSeconds(seconds);
            return jdbc.update(
                    "UPDATE t_denoise_worker_lease SET expires_at = :expiresAt, "
                            + "heartbeat_at = UTC_TIMESTAMP(3), updated_at = UTC_TIMESTAMP(3) "
                            + "WHERE id = 1 AND owner = :owner",
                    new MapSqlParameterSource()
                            .addValue("owner", owner)
                            .addValue("expiresAt", TimeSupport.mysqlUtc(expiresAt))) > 0;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("Worker lease 数据库当前不可用");
        }
    }

    public void releaseLease(String owner) {
        try {
            jdbc.update(
                    "UPDATE t_denoise_worker_lease SET owner = NULL, expires_at = NULL, "
                            + "heartbeat_at = NULL, updated_at = UTC_TIMESTAMP(3) "
                            + "WHERE id = 1 AND owner = :owner",
                    new MapSqlParameterSource("owner", owner));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("Worker lease 数据库当前不可用");
        }
    }

    public LeaseInfo lease() {
        try {
            List<LeaseInfo> rows = jdbc.query(
                    "SELECT owner, expires_at FROM t_denoise_worker_lease WHERE id = 1",
                    new MapSqlParameterSource(),
                    (rs, rowNum) -> new LeaseInfo(
                            rs.getString("owner"),
                            TimeSupport.rfc3339FromMysql(rs.getString("expires_at"))));
            return rows.isEmpty() ? new LeaseInfo(null, null) : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("Worker lease 数据库当前不可用");
        }
    }

    public int cleanup(int retentionDays) {
        try {
            Instant cutoff = Instant.now().minusSeconds(retentionDays * 86400L);
            int runs = jdbc.update(
                    "DELETE FROM t_denoise_run WHERE started_at < :cutoff AND status <> 'RUNNING'",
                    new MapSqlParameterSource("cutoff", TimeSupport.mysqlUtc(cutoff)));
            return runs;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("运行数据库当前不可用");
        }
    }

    public boolean ping() {
        try {
            Integer value = jdbc.queryForObject("SELECT 1", new MapSqlParameterSource(), Integer.class);
            return value != null && value == 1;
        } catch (DataAccessException exception) {
            return false;
        }
    }

    private MapSqlParameterSource runParams(Instant from, Instant to, String status, String mode) {
        return new MapSqlParameterSource()
                .addValue("from", TimeSupport.mysqlUtc(from))
                .addValue("to", TimeSupport.mysqlUtc(to))
                .addValue("status", blankToNull(status))
                .addValue("mode", blankToNull(mode));
    }

    private RunRecord mapRun(java.sql.ResultSet rs) throws java.sql.SQLException {
        RunRecord run = new RunRecord();
        run.runId = rs.getString("run_id");
        run.mode = rs.getString("mode");
        run.scheduledFor = TimeSupport.rfc3339FromMysql(rs.getString("scheduled_for"));
        run.status = rs.getString("status");
        run.rangeFrom = TimeSupport.rfc3339FromMysql(rs.getString("range_from"));
        run.rangeTo = TimeSupport.rfc3339FromMysql(rs.getString("range_to"));
        run.startedAt = TimeSupport.rfc3339FromMysql(rs.getString("started_at"));
        run.finishedAt = TimeSupport.rfc3339FromMysql(rs.getString("finished_at"));
        run.scannedEvents = rs.getLong("scanned_events");
        run.suppressedEvents = rs.getLong("suppressed_events");
        run.keptEvents = rs.getLong("kept_events");
        run.mergedClusters = rs.getLong("merged_clusters");
        run.mergedEvents = rs.getLong("merged_events");
        run.errorMessage = rs.getString("error_message");
        run.operator = rs.getString("operator");
        run.createdAt = TimeSupport.rfc3339FromMysql(rs.getString("create_time"));
        return run;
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

    public record LeaseInfo(String owner, String expiresAt) {
    }
}
