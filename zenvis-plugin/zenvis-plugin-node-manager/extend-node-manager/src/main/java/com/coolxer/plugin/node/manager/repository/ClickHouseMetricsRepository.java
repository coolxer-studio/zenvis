package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.MetricPoint;
import com.coolxer.plugin.node.manager.util.TimeSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class ClickHouseMetricsRepository {

    private static final Logger LOG = LoggerFactory.getLogger(ClickHouseMetricsRepository.class);
    private static final String SAMPLE_TABLE = "zenvis.node_manager_metric_sample";
    private static final String HEARTBEAT_TABLE = "zenvis.node_manager_heartbeat_event";

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final List<Object[]> sampleBuffer = new ArrayList<>();
    private final Object lock = new Object();

    public ClickHouseMetricsRepository(@Qualifier("clickHouseDataSource") DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.namedJdbc = new NamedParameterJdbcTemplate(dataSource);
    }

    public void insertSample(String nodeUid, Map<String, Object> metrics, Instant collectedAt) {
        Object[] row = {
                nodeUid,
                Timestamp.from(collectedAt == null ? Instant.now() : collectedAt),
                decimal(metrics.get("cpu_percent")),
                number(metrics.get("memory_used_bytes")),
                number(metrics.get("memory_total_bytes")),
                decimal(metrics.get("memory_percent")),
                number(metrics.get("disk_used_bytes")),
                number(metrics.get("disk_total_bytes")),
                decimal(metrics.get("disk_percent")),
                decimal(metrics.get("load1")),
                decimal(metrics.get("load5")),
                decimal(metrics.get("load15")),
                number(metrics.get("net_rx_rate")),
                number(metrics.get("net_tx_rate")),
                number(metrics.get("process_count")),
                number(metrics.get("uptime_seconds")),
                string(metrics.get("agent_version")),
                string(metrics.get("hostname")),
                string(metrics.get("os")),
                string(metrics.get("arch")),
                string(metrics.get("platform"))
        };
        synchronized (lock) {
            sampleBuffer.add(row);
            if (sampleBuffer.size() >= 200) {
                flushLocked();
            }
        }
    }

    public void flush() {
        synchronized (lock) {
            flushLocked();
        }
    }

    private void flushLocked() {
        if (sampleBuffer.isEmpty()) {
            return;
        }
        List<Object[]> batch = new ArrayList<>(sampleBuffer);
        sampleBuffer.clear();
        try {
            jdbc.batchUpdate("INSERT INTO " + SAMPLE_TABLE + " (node_uid, collect_time, cpu_percent, "
                            + "memory_used_bytes, memory_total_bytes, memory_percent, disk_used_bytes, "
                            + "disk_total_bytes, disk_percent, load1, load5, load15, net_rx_rate, net_tx_rate, "
                            + "process_count, uptime_seconds, agent_version, hostname, os, arch, platform) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    batch);
        } catch (Exception exception) {
            LOG.warn("ClickHouse 指标批量写入失败，仅保留 MySQL 最新状态: {}", exception.getMessage());
        }
    }

    public void insertHeartbeat(String nodeUid, boolean success, long latencyMillis, String errorCode,
                                String errorSummary, String agentVersion, int httpStatus, String errorKind) {
        try {
            jdbc.update("INSERT INTO " + HEARTBEAT_TABLE + " (node_uid, event_time, success, latency_ms, "
                            + "error_code, error_summary, agent_version, status, http_status, error_kind) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    nodeUid, Timestamp.from(Instant.now()), success, latencyMillis,
                    nullSafe(errorCode), nullSafe(trim(errorSummary, 1000)), nullSafe(agentVersion),
                    success ? "ONLINE" : "FAILED", httpStatus, nullSafe(errorKind));
        } catch (Exception exception) {
            LOG.warn("ClickHouse 心跳写入失败: {}", exception.getMessage());
        }
    }

    public List<MetricPoint> queryAggregated(List<String> nodeUids, Instant from, Instant to, int bucketMinutes) {
        if (nodeUids == null || nodeUids.isEmpty()) {
            return List.of();
        }
        String sql = aggregateSql(bucketMinutes);
        try {
            MapSqlParameterSource params = new MapSqlParameterSource("nodeUids", nodeUids)
                    .addValue("fromMillis", from.toEpochMilli())
                    .addValue("toMillis", to.toEpochMilli());
            return namedJdbc.query(sql, params,
                    (rs, rowNum) -> new MetricPoint(
                            TimeSupport.iso(rs, "bucket"),
                            rs.getDouble("cpu_percent"),
                            rs.getLong("memory_used_bytes"),
                            rs.getLong("memory_total_bytes"),
                            rs.getDouble("memory_percent"),
                            rs.getLong("disk_used_bytes"),
                            rs.getLong("disk_total_bytes"),
                            rs.getDouble("disk_percent"),
                            rs.getDouble("load1"),
                            rs.getDouble("load5"),
                            rs.getDouble("load15"),
                            rs.getLong("net_rx_rate"),
                            rs.getLong("net_tx_rate"),
                            rs.getLong("process_count"),
                            rs.getLong("uptime_seconds"),
                            rs.getString("agent_version")));
        } catch (Exception exception) {
            LOG.warn("ClickHouse 指标查询失败: {}", exception.getMessage());
            throw ApiException.unavailable("指标存储当前不可用");
        }
    }

    static String aggregateSql(int bucketMinutes) {
        int safeBucket = Math.max(1, Math.min(1440, bucketMinutes));
        return "SELECT bucket, cpu_percent, "
                + "memory_used_bytes, memory_total_bytes, "
                + "CASE WHEN memory_total_bytes > 0 "
                + "THEN memory_used_bytes * 100.0 / memory_total_bytes ELSE 0 END AS memory_percent, "
                + "disk_used_bytes, disk_total_bytes, "
                + "CASE WHEN disk_total_bytes > 0 "
                + "THEN disk_used_bytes * 100.0 / disk_total_bytes ELSE 0 END AS disk_percent, "
                + "load1, load5, load15, net_rx_rate, net_tx_rate, process_count, uptime_seconds, agent_version "
                + "FROM ("
                + "SELECT bucket, avg(cpu_percent) AS cpu_percent, "
                + "sum(memory_used_bytes) AS memory_used_bytes, "
                + "sum(memory_total_bytes) AS memory_total_bytes, "
                + "sum(disk_used_bytes) AS disk_used_bytes, "
                + "sum(disk_total_bytes) AS disk_total_bytes, "
                + "avg(load1) AS load1, avg(load5) AS load5, avg(load15) AS load15, "
                + "sum(net_rx_rate) AS net_rx_rate, sum(net_tx_rate) AS net_tx_rate, "
                + "sum(process_count) AS process_count, max(uptime_seconds) AS uptime_seconds, "
                + "any(agent_version) AS agent_version FROM ("
                + "SELECT toStartOfInterval(collect_time, INTERVAL " + safeBucket + " MINUTE) AS bucket, "
                + "node_uid, avg(cpu_percent) AS cpu_percent, "
                + "avg(memory_used_bytes) AS memory_used_bytes, avg(memory_total_bytes) AS memory_total_bytes, "
                + "avg(disk_used_bytes) AS disk_used_bytes, avg(disk_total_bytes) AS disk_total_bytes, "
                + "avg(load1) AS load1, avg(load5) AS load5, avg(load15) AS load15, "
                + "avg(net_rx_rate) AS net_rx_rate, avg(net_tx_rate) AS net_tx_rate, "
                + "avg(process_count) AS process_count, max(uptime_seconds) AS uptime_seconds, "
                + "any(agent_version) AS agent_version "
                + "FROM " + SAMPLE_TABLE + " WHERE node_uid IN (:nodeUids) "
                + "AND collect_time >= fromUnixTimestamp64Milli(:fromMillis) "
                + "AND collect_time <= fromUnixTimestamp64Milli(:toMillis) "
                + "GROUP BY bucket, node_uid"
                + ") GROUP BY bucket"
                + ") ORDER BY bucket ASC LIMIT 2000";
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static long number(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return value == null ? 0 : Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private static double decimal(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return value == null ? 0 : Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
