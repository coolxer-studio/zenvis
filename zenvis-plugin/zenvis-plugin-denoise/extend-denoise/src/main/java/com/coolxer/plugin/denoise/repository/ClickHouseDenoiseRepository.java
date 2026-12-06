package com.coolxer.plugin.denoise.repository;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.api.PageData;
import com.coolxer.plugin.denoise.model.ApiModels.DecisionView;
import com.coolxer.plugin.denoise.model.ApiModels.PriorityPoint;
import com.coolxer.plugin.denoise.model.ApiModels.RawEventView;
import com.coolxer.plugin.denoise.model.ApiModels.ResultView;
import com.coolxer.plugin.denoise.model.ApiModels.SourcePoint;
import com.coolxer.plugin.denoise.model.ApiModels.TrendPoint;
import com.coolxer.plugin.denoise.model.EngineModels.Cursor;
import com.coolxer.plugin.denoise.model.EngineModels.DecisionRecord;
import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.model.EngineModels.ResultRecord;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.coolxer.plugin.denoise.util.TimeSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Component
public class ClickHouseDenoiseRepository {

    private static final Logger LOG = LoggerFactory.getLogger(ClickHouseDenoiseRepository.class);

    private static final String RAW_COLUMNS =
            "event_uid, schema_version, source_id, source_name, product, vendor, log_type, "
                    + "event_id, event_time, received_at, severity, category, rule_id, rule_name, "
                    + "attack_stage, src_ip, src_port, dst_ip, dst_port, user_name, host_name, "
                    + "asset_id, asset_criticality, action, outcome, handling_status, confidence, "
                    + "message, raw_payload, labels, ext, zenvis_insert_time, zenvis_id";

    private static final String WORKER_COLUMNS =
            "event_uid, schema_version, source_id, source_name, product, vendor, log_type, "
                    + "event_id, event_time, received_at, severity, category, rule_id, rule_name, "
                    + "attack_stage, src_ip, src_port, dst_ip, dst_port, user_name, host_name, "
                    + "asset_id, asset_criticality, action, outcome, handling_status, confidence, "
                    + "message, raw_payload, labels, ext, zenvis_insert_time, zenvis_id";

    private static final String KEY_COLUMNS = "event_uid, zenvis_insert_time, zenvis_id";

    /**
     * 回表只读取 Worker 需要的列，并限制并发读取线程数，避免 8 GiB 实例上
     * 因多线程读缓冲叠加触发 MEMORY_LIMIT_EXCEEDED。
     */
    private static final String WORKER_SETTINGS = " SETTINGS max_threads = 4";

    private static final String CURSOR_PREDICATE =
            " (zenvis_insert_time, zenvis_id) > (toDateTime64(:time, 3, 'Asia/Shanghai'), toUUID(:id))";

    private static final String DECISION_COLUMNS =
            "event_uid, run_id, source_id, event_time, received_at, handling_status, fingerprint, "
                    + "static_decision, static_rule_id, dynamic_rule_id, "
                    + "cluster_id, result_id, decision, suppress_reason, late_event, "
                    + "asset_id, user_name, src_ip, dst_ip, severity, attack_stage, asset_criticality, "
                    + "confidence, updated_at";

    private static final String RESULT_COLUMNS =
            "result_id, result_type, cluster_id, dynamic_rule_id, representative_event_uid, "
                    + "source_id, source_name, product, vendor, log_type, event_id, rule_id, rule_name, "
                    + "category, severity, attack_stage, src_ip, dst_ip, user_name, host_name, asset_id, "
                    + "asset_criticality, message, first_event_time, last_event_time, member_count, "
                    + "risk_score, priority, score_breakdown, priority_reason, "
                    + "late_event, detail_json, created_at, updated_at";

    private final NamedParameterJdbcTemplate jdbc;

    public ClickHouseDenoiseRepository(@Qualifier("clickHouseDataSource") DataSource dataSource) {
        this.jdbc = new NamedParameterJdbcTemplate(new JdbcTemplate(dataSource));
    }

    /**
     * 一批原始事件及其在接入时间上的结束水位。
     */
    public record EventBatch(Cursor lastCursor, List<RawEvent> events) {
    }

    /**
     * 读取业务时间窗口内的一批事件。
     *
     * <p>原始表物理排序键是 event_uid，按 zenvis_insert_time 排序必须全量排序。
     * 因此先用窄列做 keyset top-N 定位批次边界，再用 event_uid 回表读取 Worker
     * 所需列。业务时间 {@code event_time} 是最终判定条件，接入时间
     * {@code received_at} 仅用于分区裁剪，两者同时应用在边界查询和回表查询中。</p>
     */
    public EventBatch loadEventsInRange(Instant from, Instant to,
                                        Instant receivedFrom, Instant receivedTo,
                                        Cursor cursor, int limit) {
        return loadEvents(from, to, receivedFrom, receivedTo, cursor, limit);
    }

    private EventBatch loadEvents(Instant from, Instant to,
                                  Instant receivedFrom, Instant receivedTo,
                                  Cursor cursor, int limit) {
        List<String> predicates = new ArrayList<>();
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("limit", Math.max(1, limit));
        if (from != null && to != null) {
            predicates.add("event_time >= :from AND event_time < :to"
                    + " AND received_at >= :receivedFrom AND received_at < :receivedTo");
            params.addValue("from", TimeSupport.clickhouseTime(from))
                    .addValue("to", TimeSupport.clickhouseTime(to))
                    .addValue("receivedFrom", TimeSupport.clickhouseTime(receivedFrom))
                    .addValue("receivedTo", TimeSupport.clickhouseTime(receivedTo));
        }
        if (cursor != null) {
            predicates.add(CURSOR_PREDICATE.trim());
            params.addValue("time", TimeSupport.clickhouseTime(cursor.insertTime))
                    .addValue("id", cursor.zenvisId);
        }
        String where = predicates.isEmpty() ? "" : " WHERE " + String.join(" AND ", predicates);
        List<Cursor> keys;
        try {
            keys = jdbc.query(
                    "SELECT " + KEY_COLUMNS + " FROM denoise_raw_event" + where
                            + " ORDER BY zenvis_insert_time ASC, zenvis_id ASC LIMIT :limit",
                    params,
                    (rs, rowNum) -> new Cursor(
                            TimeSupport.rfc3339FromClickhouse(rs.getString("zenvis_insert_time")),
                            rs.getString("zenvis_id")));
        } catch (DataAccessException exception) {
            LOG.error("读取降噪批次边界失败", exception);
            throw ApiException.unavailable("ClickHouse 原始事件不可用");
        }
        if (keys.isEmpty()) {
            return new EventBatch(null, List.of());
        }
        Cursor lastCursor = keys.get(keys.size() - 1);
        if (lastCursor.insertTime == null || lastCursor.zenvisId == null) {
            throw ApiException.unavailable("ClickHouse 原始事件缺少接入水位");
        }
        try {
            List<RawEvent> events = jdbc.query(
                    "SELECT " + WORKER_COLUMNS + " FROM denoise_raw_event"
                            + " WHERE event_uid IN (SELECT event_uid FROM denoise_raw_event" + where
                            + " ORDER BY zenvis_insert_time ASC, zenvis_id ASC LIMIT :limit)"
                            + WORKER_SETTINGS,
                    params,
                    (rs, rowNum) -> mapWorkerRaw(rs));
            return new EventBatch(lastCursor, events);
        } catch (DataAccessException exception) {
            LOG.error("读取降噪原始事件失败", exception);
            throw ApiException.unavailable("ClickHouse 原始事件不可用");
        }
    }

    public RawEvent findEvent(String eventUid) {
        try {
            List<RawEvent> events = queryRaw(
                    "SELECT " + RAW_COLUMNS + " FROM denoise_raw_event FINAL"
                            + " WHERE event_uid = :eventUid LIMIT 1",
                    new MapSqlParameterSource("eventUid", eventUid));
            return events.isEmpty() ? null : events.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 原始事件不可用");
        }
    }

    public PageData<RawEventView> searchEvents(Instant from, Instant to, String sourceId,
                                                String severity, String handlingStatus, String keyword,
                                                boolean includeMessage, int page, int perPage) {
        try {
            StringBuilder where = new StringBuilder(
                    " WHERE received_at >= :from AND received_at <= :to"
                            + " AND (:sourceId IS NULL OR source_id = :sourceId)"
                            + " AND (:severity IS NULL OR severity = :severity)"
                            + " AND (:handlingStatus IS NULL OR handling_status = :handlingStatus)");
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("from", TimeSupport.clickhouseTime(from))
                    .addValue("to", TimeSupport.clickhouseTime(to))
                    .addValue("sourceId", blankToNull(sourceId))
                    .addValue("severity", blankToNull(severity))
                    .addValue("handlingStatus", blankToNull(handlingStatus));
            appendKeyword(where, params, keyword, includeMessage,
                    List.of("event_uid", "event_id", "rule_id", "src_ip", "dst_ip", "user_name", "host_name"),
                    "message");
            Long total = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM denoise_raw_event FINAL" + where,
                    params,
                    Long.class);
            params.addValue("limit", perPage).addValue("offset", (page - 1L) * perPage);
            List<String> eventUids = jdbc.query(
                    "SELECT event_uid FROM denoise_raw_event FINAL" + where
                            + " ORDER BY received_at DESC, event_uid ASC LIMIT :limit OFFSET :offset",
                    params,
                    (rs, rowNum) -> rs.getString("event_uid"));
            if (eventUids.isEmpty()) {
                return new PageData<>(List.of(), total == null ? 0L : total, page, perPage);
            }
            List<RawEvent> events = queryRaw(
                    "SELECT " + RAW_COLUMNS + " FROM denoise_raw_event FINAL"
                            + " WHERE event_uid IN (:uids)"
                            + " ORDER BY received_at DESC, event_uid ASC",
                    new MapSqlParameterSource("uids", eventUids));
            return new PageData<>(events.stream().map(this::toView).toList(),
                    total == null ? 0L : total, page, perPage);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 原始事件查询不可用");
        }
    }

    public PageData<DecisionView> searchSuppressions(Instant from, Instant to, String sourceId,
                                                     String staticDecision, Long staticRuleId,
                                                     String keyword,
                                                     int page, int perPage) {
        try {
            StringBuilder where = new StringBuilder(
                    " WHERE decision = 'SUPPRESSED' AND event_time >= :from AND event_time <= :to"
                            + " AND (:sourceId IS NULL OR source_id = :sourceId)"
                            + " AND (:staticDecision IS NULL OR static_decision = :staticDecision)"
                            + " AND (:staticRuleId IS NULL OR static_rule_id = :staticRuleId)");
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("from", TimeSupport.clickhouseTime(from))
                    .addValue("to", TimeSupport.clickhouseTime(to))
                    .addValue("sourceId", blankToNull(sourceId))
                    .addValue("staticDecision", blankToNull(staticDecision))
                    .addValue("staticRuleId", staticRuleId);
            appendKeyword(where, params, keyword, false,
                    List.of("event_uid", "result_id", "suppress_reason"), null);
            Long total = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM denoise_event_decision FINAL" + where,
                    params,
                    Long.class);
            params.addValue("limit", perPage).addValue("offset", (page - 1L) * perPage);
            List<DecisionView> rows = jdbc.query(
                    "SELECT " + DECISION_COLUMNS + " FROM denoise_event_decision FINAL" + where
                            + " ORDER BY event_time DESC, event_uid ASC LIMIT :limit OFFSET :offset",
                    params,
                    (rs, rowNum) -> toView(mapDecision(rs)));
            return new PageData<>(rows, total == null ? 0L : total, page, perPage);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 静态命中审计查询不可用");
        }
    }

    public PageData<ResultView> searchResults(Instant from, Instant to, String priority,
                                              String resultType, String sourceId, String keyword,
                                              boolean includeMessage, int page, int perPage) {
        try {
            StringBuilder where = new StringBuilder(
                    " WHERE member_count > 0 AND last_event_time >= :from AND last_event_time <= :to"
                            + " AND (:sourceId IS NULL OR source_id = :sourceId)");
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("from", TimeSupport.clickhouseTime(from))
                    .addValue("to", TimeSupport.clickhouseTime(to))
                    .addValue("sourceId", blankToNull(sourceId));
            appendIn(where, params, "priority", priority, "priorities");
            appendIn(where, params, "result_type", resultType, "resultTypes");
            appendKeyword(where, params, keyword, includeMessage,
                    List.of("result_id", "representative_event_uid", "event_id", "rule_id",
                            "src_ip", "dst_ip", "user_name", "host_name"), "message");
            Long total = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM denoise_result FINAL" + where,
                    params,
                    Long.class);
            params.addValue("limit", perPage).addValue("offset", (page - 1L) * perPage);
            List<ResultView> rows = jdbc.query(
                    "SELECT " + RESULT_COLUMNS + " FROM denoise_result FINAL" + where
                            + " ORDER BY risk_score DESC, last_event_time DESC, result_id ASC"
                            + " LIMIT :limit OFFSET :offset",
                    params,
                    (rs, rowNum) -> toView(mapResult(rs)));
            return new PageData<>(rows, total == null ? 0L : total, page, perPage);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 降噪结果查询不可用");
        }
    }

    public ResultRecord findResult(String resultId) {
        try {
            List<ResultRecord> rows = jdbc.query(
                    "SELECT " + RESULT_COLUMNS + " FROM denoise_result FINAL"
                            + " WHERE result_id = :resultId AND member_count > 0 LIMIT 1",
                    new MapSqlParameterSource("resultId", resultId),
                    (rs, rowNum) -> mapResult(rs));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 降噪结果不可用");
        }
    }

    public Map<String, ResultRecord> resultsByIds(Collection<String> resultIds) {
        if (resultIds == null || resultIds.isEmpty()) {
            return Map.of();
        }
        try {
            Map<String, ResultRecord> results = new LinkedHashMap<>();
            List<String> values = new ArrayList<>(new LinkedHashSet<>(resultIds));
            for (int start = 0; start < values.size(); start += 500) {
                List<String> chunk = values.subList(start, Math.min(start + 500, values.size()));
                List<ResultRecord> rows = jdbc.query(
                        "SELECT " + RESULT_COLUMNS + " FROM denoise_result FINAL"
                                + " WHERE result_id IN (:ids) AND member_count > 0",
                        new MapSqlParameterSource("ids", chunk),
                        (rs, rowNum) -> mapResult(rs));
                rows.forEach(result -> results.put(result.resultId, result));
            }
            return results;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 降噪结果不可用");
        }
    }

    public List<DecisionRecord> decisionsForResult(String resultId) {
        try {
            return jdbc.query(
                    "SELECT " + DECISION_COLUMNS + " FROM denoise_event_decision FINAL"
                            + " WHERE result_id = :resultId ORDER BY event_time ASC, event_uid ASC",
                    new MapSqlParameterSource("resultId", resultId),
                    (rs, rowNum) -> mapDecision(rs));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 决策明细不可用");
        }
    }

    /**
     * 批量读取多个结果的成员决策，避免按结果逐条查询形成 N+1。
     */
    public Map<String, List<DecisionRecord>> decisionsForResults(Collection<String> resultIds) {
        if (resultIds == null || resultIds.isEmpty()) {
            return Map.of();
        }
        try {
            Map<String, List<DecisionRecord>> decisions = new LinkedHashMap<>();
            List<String> values = new ArrayList<>(new LinkedHashSet<>(resultIds));
            for (int start = 0; start < values.size(); start += 500) {
                List<String> chunk = values.subList(start, Math.min(start + 500, values.size()));
                List<DecisionRecord> rows = jdbc.query(
                        "SELECT " + DECISION_COLUMNS + " FROM denoise_event_decision FINAL"
                                + " WHERE result_id IN (:ids) ORDER BY event_time ASC, event_uid ASC",
                        new MapSqlParameterSource("ids", chunk),
                        (rs, rowNum) -> mapDecision(rs));
                for (DecisionRecord row : rows) {
                    if (row.resultId != null) {
                        decisions.computeIfAbsent(row.resultId, key -> new ArrayList<>()).add(row);
                    }
                }
            }
            return decisions;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 决策明细不可用");
        }
    }

    public List<DecisionRecord> decisionsForEvents(Collection<String> eventUids) {
        if (eventUids == null || eventUids.isEmpty()) {
            return List.of();
        }
        try {
            List<DecisionRecord> rows = new ArrayList<>();
            List<String> values = new ArrayList<>(new LinkedHashSet<>(eventUids));
            for (int start = 0; start < values.size(); start += 500) {
                List<String> chunk = values.subList(start, Math.min(start + 500, values.size()));
                rows.addAll(jdbc.query(
                        "SELECT " + DECISION_COLUMNS + " FROM denoise_event_decision FINAL"
                                + " WHERE event_uid IN (:uids)",
                        new MapSqlParameterSource("uids", chunk),
                        (rs, rowNum) -> mapDecision(rs)));
            }
            return rows;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 决策明细不可用");
        }
    }

    public Map<String, RawEvent> eventsByUids(Collection<String> eventUids) {
        if (eventUids == null || eventUids.isEmpty()) {
            return Map.of();
        }
        try {
            Map<String, RawEvent> events = new LinkedHashMap<>();
            List<String> values = new ArrayList<>(new LinkedHashSet<>(eventUids));
            for (int start = 0; start < values.size(); start += 500) {
                List<String> chunk = values.subList(start, Math.min(start + 500, values.size()));
                List<RawEvent> rows = queryRaw(
                        "SELECT " + RAW_COLUMNS + " FROM denoise_raw_event FINAL"
                                + " WHERE event_uid IN (:uids) ORDER BY event_time ASC, event_uid ASC",
                        new MapSqlParameterSource("uids", chunk));
                for (RawEvent event : rows) {
                    events.put(event.eventUid, event);
                }
            }
            return events;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 原始事件不可用");
        }
    }

    /**
     * Worker 批量读取代表事件，不做 FINAL 合并。代表事件只用于补齐展示字段，
     * 重复版本取任意一份即可，避免宽行合并耗尽内存。
     */
    public Map<String, RawEvent> workerEventsByUids(Collection<String> eventUids) {
        if (eventUids == null || eventUids.isEmpty()) {
            return Map.of();
        }
        try {
            Map<String, RawEvent> events = new LinkedHashMap<>();
            List<String> values = new ArrayList<>(new LinkedHashSet<>(eventUids));
            for (int start = 0; start < values.size(); start += 200) {
                List<String> chunk = values.subList(start, Math.min(start + 200, values.size()));
                List<RawEvent> rows = jdbc.query(
                        "SELECT " + WORKER_COLUMNS + " FROM denoise_raw_event"
                                + " WHERE event_uid IN (:uids)" + WORKER_SETTINGS,
                        new MapSqlParameterSource("uids", chunk),
                        (rs, rowNum) -> mapWorkerRaw(rs));
                for (RawEvent event : rows) {
                    events.put(event.eventUid, event);
                }
            }
            return events;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 原始事件不可用");
        }
    }

    public void insertDecisions(List<DecisionRecord> decisions) {
        if (decisions == null || decisions.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO denoise_event_decision (" + DECISION_COLUMNS + ") VALUES ("
                + ":eventUid, :runId, :sourceId, :eventTime, :receivedAt, :handlingStatus, :fingerprint, "
                + ":staticDecision, :staticRuleId, :dynamicRuleId, :clusterId, "
                + ":resultId, :decision, :suppressReason, :lateEvent, :assetId, "
                + ":userName, :srcIp, :dstIp, :severity, :attackStage, :assetCriticality, "
                + ":confidence, :updatedAt)";
        try {
            for (int start = 0; start < decisions.size(); start += 500) {
                List<MapSqlParameterSource> batch = new ArrayList<>();
                for (DecisionRecord record : decisions.subList(start, Math.min(start + 500, decisions.size()))) {
                    batch.add(new MapSqlParameterSource()
                            .addValue("eventUid", record.eventUid)
                            .addValue("runId", record.runId)
                            .addValue("sourceId", record.sourceId)
                            .addValue("eventTime", TimeSupport.clickhouseTime(record.eventTime))
                            .addValue("receivedAt", TimeSupport.clickhouseTime(record.receivedAt))
                            .addValue("handlingStatus", record.handlingStatus)
                            .addValue("fingerprint", record.fingerprint)
                            .addValue("staticDecision", record.staticDecision)
                            .addValue("staticRuleId", record.staticRuleId)
                            .addValue("dynamicRuleId", record.dynamicRuleId)
                            .addValue("clusterId", nullToEmpty(record.clusterId))
                            .addValue("resultId", nullToEmpty(record.resultId))
                            .addValue("decision", record.decision)
                            .addValue("suppressReason", nullToEmpty(record.suppressReason))
                            .addValue("lateEvent", record.lateEvent ? 1 : 0)
                            .addValue("assetId", nullToEmpty(record.assetId))
                            .addValue("userName", nullToEmpty(record.userName))
                            .addValue("srcIp", nullToEmpty(record.srcIp))
                            .addValue("dstIp", nullToEmpty(record.dstIp))
                            .addValue("severity", nullToEmpty(record.severity))
                            .addValue("attackStage", nullToEmpty(record.attackStage))
                            .addValue("assetCriticality", nullToEmpty(record.assetCriticality))
                            .addValue("confidence", record.confidence)
                            .addValue("updatedAt", TimeSupport.clickhouseTime(record.updatedAt)));
                }
                jdbc.batchUpdate(sql, batch.toArray(MapSqlParameterSource[]::new));
            }
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 决策写入不可用");
        }
    }

    public void insertResults(List<ResultRecord> results) {
        if (results == null || results.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO denoise_result (" + RESULT_COLUMNS + ") VALUES ("
                + ":resultId, :resultType, :clusterId, :dynamicRuleId, :representativeEventUid, "
                + ":sourceId, :sourceName, :product, :vendor, :logType, :eventId, :ruleId, :ruleName, "
                + ":category, :severity, :attackStage, :srcIp, :dstIp, :userName, :hostName, :assetId, "
                + ":assetCriticality, :message, :firstEventTime, :lastEventTime, :memberCount, "
                + ":riskScore, :priority, :scoreBreakdown, :priorityReason, "
                + ":lateEvent, :detailJson, :createdAt, :updatedAt)";
        try {
            List<MapSqlParameterSource> batch = new ArrayList<>();
            for (ResultRecord record : results) {
                batch.add(new MapSqlParameterSource()
                        .addValue("resultId", record.resultId)
                        .addValue("resultType", record.resultType)
                        .addValue("clusterId", nullToEmpty(record.clusterId))
                        .addValue("dynamicRuleId", record.dynamicRuleId)
                        .addValue("representativeEventUid", nullToEmpty(record.representativeEventUid))
                        .addValue("sourceId", nullToEmpty(record.sourceId))
                        .addValue("sourceName", nullToEmpty(record.sourceName))
                        .addValue("product", nullToEmpty(record.product))
                        .addValue("vendor", nullToEmpty(record.vendor))
                        .addValue("logType", nullToEmpty(record.logType))
                        .addValue("eventId", nullToEmpty(record.eventId))
                        .addValue("ruleId", nullToEmpty(record.ruleId))
                        .addValue("ruleName", nullToEmpty(record.ruleName))
                        .addValue("category", nullToEmpty(record.category))
                        .addValue("severity", nullToEmpty(record.severity))
                        .addValue("attackStage", nullToEmpty(record.attackStage))
                        .addValue("srcIp", nullToEmpty(record.srcIp))
                        .addValue("dstIp", nullToEmpty(record.dstIp))
                        .addValue("userName", nullToEmpty(record.userName))
                        .addValue("hostName", nullToEmpty(record.hostName))
                        .addValue("assetId", nullToEmpty(record.assetId))
                        .addValue("assetCriticality", nullToEmpty(record.assetCriticality))
                        .addValue("message", nullToEmpty(record.message))
                        .addValue("firstEventTime", TimeSupport.clickhouseTime(record.firstEventTime))
                        .addValue("lastEventTime", TimeSupport.clickhouseTime(record.lastEventTime))
                        .addValue("memberCount", record.memberCount)
                        .addValue("riskScore", record.riskScore)
                        .addValue("priority", record.priority)
                        .addValue("scoreBreakdown", nullToEmpty(record.scoreBreakdown))
                        .addValue("priorityReason", nullToEmpty(record.priorityReason))
                        .addValue("lateEvent", record.lateEvent ? 1 : 0)
                        .addValue("detailJson", nullToEmpty(record.detailJson))
                        .addValue("createdAt", TimeSupport.clickhouseTime(record.createdAt))
                        .addValue("updatedAt", TimeSupport.clickhouseTime(record.updatedAt)));
            }
            jdbc.batchUpdate(sql, batch.toArray(MapSqlParameterSource[]::new));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("ClickHouse 结果写入不可用");
        }
    }

    public OverviewCounts overviewCounts(Instant from, Instant to) {
        try {
            Map<String, Object> rawRow = jdbc.queryForMap(
                    "SELECT countIf(event_time >= :from AND event_time <= :to) AS raw_events, "
                            + "countIf(received_at >= :from AND received_at <= :to) AS received_events "
                            + "FROM denoise_raw_event FINAL",
                    rangeParams(from, to));
            Map<String, Object> decisionRow = jdbc.queryForMap(
                    "SELECT countIf(decision = 'SUPPRESSED') AS suppressed, "
                            + "countIf(decision = 'KEPT') AS kept "
                            + "FROM denoise_event_decision FINAL"
                            + " WHERE event_time >= :from AND event_time <= :to",
                    rangeParams(from, to));
            Map<String, Object> resultRow = jdbc.queryForMap(
                    "SELECT countIf(result_type <> 'EVENT') AS cluster_results, "
                            + "countIf(result_type <> 'EVENT' AND member_count > 1) AS merged_clusters, "
                            + "sumIf(member_count, result_type <> 'EVENT' AND member_count > 1) AS merged_events, "
                            + "countIf(priority = 'P0') AS p0, countIf(priority = 'P1') AS p1 "
                            + "FROM denoise_result FINAL"
                            + " WHERE member_count > 0"
                            + " AND last_event_time >= :from AND last_event_time <= :to",
                    rangeParams(from, to));
            return new OverviewCounts(
                    longValue(rawRow.get("raw_events")),
                    longValue(rawRow.get("received_events")),
                    longValue(decisionRow.get("suppressed")),
                    longValue(decisionRow.get("kept")),
                    longValue(resultRow.get("cluster_results")),
                    longValue(resultRow.get("merged_clusters")),
                    longValue(resultRow.get("merged_events")),
                    longValue(resultRow.get("p0")),
                    longValue(resultRow.get("p1")));
        } catch (DataAccessException exception) {
            LOG.error("ClickHouse 概览统计查询失败", exception);
            throw ApiException.unavailable("ClickHouse 统计不可用");
        }
    }

    public List<TrendPoint> trend(Instant from, Instant to) {
        try {
            Map<String, long[]> buckets = new TreeMap<>();
            jdbc.query("SELECT toStartOfHour(event_time) AS bucket, count() AS amount "
                            + "FROM denoise_raw_event FINAL"
                            + " WHERE event_time >= :from AND event_time <= :to"
                            + " GROUP BY bucket ORDER BY bucket",
                    rangeParams(from, to),
                    rs -> {
                        String bucket = TimeSupport.rfc3339FromClickhouse(rs.getString("bucket"));
                        buckets.computeIfAbsent(bucket, key -> new long[3])[0] = rs.getLong("amount");
                    });
            jdbc.query("SELECT toStartOfHour(event_time) AS bucket, "
                            + "countIf(decision = 'SUPPRESSED') AS suppressed, "
                            + "countIf(decision = 'KEPT') AS kept "
                            + "FROM denoise_event_decision FINAL"
                            + " WHERE event_time >= :from AND event_time <= :to"
                            + " GROUP BY bucket ORDER BY bucket",
                    rangeParams(from, to),
                    rs -> {
                        String bucket = TimeSupport.rfc3339FromClickhouse(rs.getString("bucket"));
                        long[] values = buckets.computeIfAbsent(bucket, key -> new long[3]);
                        values[1] = rs.getLong("suppressed");
                        values[2] = rs.getLong("kept");
                    });
            List<TrendPoint> points = new ArrayList<>();
            buckets.forEach((bucket, values) ->
                    points.add(new TrendPoint(bucket, values[0], values[1], values[2])));
            return points;
        } catch (DataAccessException exception) {
            LOG.error("ClickHouse 趋势统计查询失败", exception);
            throw ApiException.unavailable("ClickHouse 趋势统计不可用");
        }
    }

    public List<PriorityPoint> priorityDistribution(Instant from, Instant to) {
        try {
            return jdbc.query(
                    "SELECT priority, count() AS amount FROM denoise_result FINAL"
                            + " WHERE member_count > 0"
                            + " AND last_event_time >= :from AND last_event_time <= :to"
                            + " GROUP BY priority ORDER BY priority ASC",
                    rangeParams(from, to),
                    (rs, rowNum) -> new PriorityPoint(rs.getString("priority"), rs.getLong("amount")));
        } catch (DataAccessException exception) {
            LOG.error("ClickHouse 优先级统计查询失败", exception);
            throw ApiException.unavailable("ClickHouse 优先级统计不可用");
        }
    }

    public List<SourcePoint> sourceDistribution(Instant from, Instant to, int limit) {
        try {
            return jdbc.query(
                    "SELECT source_id, source_name, count() AS amount FROM denoise_raw_event FINAL"
                            + " WHERE event_time >= :from AND event_time <= :to"
                            + " GROUP BY source_id, source_name ORDER BY amount DESC LIMIT :limit",
                    rangeParams(from, to).addValue("limit", limit),
                    (rs, rowNum) -> new SourcePoint(rs.getString("source_id"),
                            rs.getString("source_name"), rs.getLong("amount")));
        } catch (DataAccessException exception) {
            LOG.error("ClickHouse 数据源统计查询失败", exception);
            throw ApiException.unavailable("ClickHouse 数据源统计不可用");
        }
    }

    /**
     * 按本次运行写入结果的时间范围统计合并簇与合并成员数。
     * 运行期间可能分片聚合多次，只统计结果表最终版本可避免重复累计。
     */
    public MergedStats mergedStats(Instant updatedFrom, Instant updatedTo) {
        try {
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT countIf(member_count > 1) AS merged_clusters, "
                            + "sumIf(member_count, member_count > 1) AS merged_events "
                            + "FROM denoise_result FINAL"
                            + " WHERE updated_at >= :from AND updated_at < :to",
                    rangeParams(updatedFrom, updatedTo));
            return new MergedStats(longValue(row.get("merged_clusters")),
                    longValue(row.get("merged_events")));
        } catch (DataAccessException exception) {
            LOG.error("ClickHouse 合并统计查询失败", exception);
            throw ApiException.unavailable("ClickHouse 统计不可用");
        }
    }

    public boolean ping() {
        try {
            jdbc.queryForObject("SELECT 1", new MapSqlParameterSource(), Long.class);
            return true;
        } catch (DataAccessException exception) {
            return false;
        }
    }

    public RawEventView toView(RawEvent event) {
        return new RawEventView(
                event.eventUid, event.sourceId, event.sourceName, event.product, event.vendor,
                event.logType, event.eventId, TimeSupport.rfc3339FromClickhouse(event.eventTime),
                TimeSupport.rfc3339FromClickhouse(event.receivedAt), event.severity, event.category,
                event.ruleId, event.ruleName, event.attackStage, event.srcIp, event.srcPort,
                event.dstIp, event.dstPort, event.userName, event.hostName, event.assetId,
                event.assetCriticality, event.action, event.outcome, event.handlingStatus,
                event.confidence, event.message, event.rawPayload, eventJson(event));
    }

    public DecisionView toView(DecisionRecord record) {
        return new DecisionView(
                record.eventUid, record.decision, record.staticDecision, record.suppressReason, record.staticRuleId,
                record.dynamicRuleId, record.clusterId, record.resultId,
                record.lateEvent, record.runId,
                TimeSupport.rfc3339FromClickhouse(record.updatedAt));
    }

    public ResultView toView(ResultRecord record) {
        return new ResultView(
                record.resultId, record.resultType, record.clusterId, record.dynamicRuleId,
                record.representativeEventUid, record.sourceId, record.sourceName, record.product,
                record.vendor, record.logType, record.eventId, record.ruleId, record.ruleName,
                record.category, record.severity, record.attackStage, record.srcIp, record.dstIp,
                record.userName, record.hostName, record.assetId, record.assetCriticality,
                record.message, TimeSupport.rfc3339FromClickhouse(record.firstEventTime),
                TimeSupport.rfc3339FromClickhouse(record.lastEventTime), record.memberCount, record.riskScore,
                record.priority, record.scoreBreakdown, record.priorityReason,
                record.lateEvent, record.detailJson,
                TimeSupport.rfc3339FromClickhouse(record.updatedAt));
    }

    /**
     * 从标准字段重建详情页使用的语义事件 JSON。该结果不保证与接入时 JSON
     * 字节级一致；厂商原始内容仍以 raw_payload 为准。
     */
    static String eventJson(RawEvent event) {
        ObjectNode json = JsonSupport.mapper().createObjectNode();
        putText(json, "event_uid", event.eventUid);
        putText(json, "schema_version", event.schemaVersion);
        putText(json, "source_id", event.sourceId);
        putText(json, "source_name", event.sourceName);
        putText(json, "product", event.product);
        putText(json, "vendor", event.vendor);
        putText(json, "log_type", event.logType);
        putText(json, "event_id", event.eventId);
        putText(json, "event_time", TimeSupport.rfc3339FromClickhouse(event.eventTime));
        putText(json, "received_at", TimeSupport.rfc3339FromClickhouse(event.receivedAt));
        putText(json, "severity", event.severity);
        putText(json, "category", event.category);
        putText(json, "rule_id", event.ruleId);
        putText(json, "rule_name", event.ruleName);
        putText(json, "attack_stage", event.attackStage);
        putText(json, "src_ip", event.srcIp);
        if (event.srcPort == null) {
            json.putNull("src_port");
        } else {
            json.put("src_port", event.srcPort);
        }
        putText(json, "dst_ip", event.dstIp);
        if (event.dstPort == null) {
            json.putNull("dst_port");
        } else {
            json.put("dst_port", event.dstPort);
        }
        putText(json, "user_name", event.userName);
        putText(json, "host_name", event.hostName);
        putText(json, "asset_id", event.assetId);
        putText(json, "asset_criticality", event.assetCriticality);
        putText(json, "action", event.action);
        putText(json, "outcome", event.outcome);
        putText(json, "handling_status", event.handlingStatus);
        if (event.confidence == null) {
            json.putNull("confidence");
        } else {
            json.put("confidence", event.confidence);
        }
        putText(json, "message", event.message);
        putText(json, "raw_payload", event.rawPayload);
        putJsonOrText(json, "labels", event.labels);
        putJsonOrText(json, "ext", event.ext);
        return JsonSupport.write(json);
    }

    private static void putText(ObjectNode json, String field, String value) {
        json.put(field, value == null ? "" : value);
    }

    private static void putJsonOrText(ObjectNode json, String field, String value) {
        if (value == null || value.isBlank()) {
            json.putNull(field);
            return;
        }
        try {
            JsonNode node = JsonSupport.mapper().readTree(value);
            if (node != null && (node.isObject() || node.isArray())) {
                json.set(field, node);
                return;
            }
        } catch (Exception ignored) {
        }
        json.put(field, value);
    }

    private void appendKeyword(StringBuilder where, MapSqlParameterSource params, String keyword,
                               boolean includeMessage, List<String> fields, String messageField) {
        if (keyword == null || keyword.isBlank()) {
            return;
        }
        String value = keyword.trim();
        params.addValue("keyword", value);
        where.append(" AND (");
        for (int index = 0; index < fields.size(); index++) {
            if (index > 0) {
                where.append(" OR ");
            }
            where.append("positionCaseInsensitiveUTF8(").append(fields.get(index))
                    .append(", :keyword) > 0");
        }
        if (includeMessage && messageField != null) {
            where.append(" OR positionCaseInsensitiveUTF8(").append(messageField)
                    .append(", :keyword) > 0");
        }
        where.append(")");
    }

    private void appendIn(StringBuilder where, MapSqlParameterSource params, String column,
                          String raw, String parameterName) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        List<String> values = new ArrayList<>();
        for (String value : raw.split(",")) {
            String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
            if (!normalized.isEmpty()) {
                values.add(normalized);
            }
        }
        if (values.isEmpty()) {
            return;
        }
        where.append(" AND ").append(column).append(" IN (:").append(parameterName).append(")");
        params.addValue(parameterName, values);
    }

    private List<RawEvent> queryRaw(String sql, MapSqlParameterSource params) {
        return jdbc.query(sql, params, (rs, rowNum) -> mapWorkerRaw(rs));
    }

    private RawEvent mapWorkerRaw(ResultSet rs) throws SQLException {
        RawEvent event = new RawEvent();
        event.eventUid = rs.getString("event_uid");
        event.schemaVersion = rs.getString("schema_version");
        event.sourceId = rs.getString("source_id");
        event.sourceName = rs.getString("source_name");
        event.product = rs.getString("product");
        event.vendor = rs.getString("vendor");
        event.logType = rs.getString("log_type");
        event.eventId = rs.getString("event_id");
        event.eventTime = TimeSupport.rfc3339FromClickhouse(rs.getString("event_time"));
        event.receivedAt = TimeSupport.rfc3339FromClickhouse(rs.getString("received_at"));
        event.severity = rs.getString("severity");
        event.category = rs.getString("category");
        event.ruleId = rs.getString("rule_id");
        event.ruleName = rs.getString("rule_name");
        event.attackStage = rs.getString("attack_stage");
        event.srcIp = rs.getString("src_ip");
        event.srcPort = nullableInt(rs.getObject("src_port"));
        event.dstIp = rs.getString("dst_ip");
        event.dstPort = nullableInt(rs.getObject("dst_port"));
        event.userName = rs.getString("user_name");
        event.hostName = rs.getString("host_name");
        event.assetId = rs.getString("asset_id");
        event.assetCriticality = rs.getString("asset_criticality");
        event.action = rs.getString("action");
        event.outcome = rs.getString("outcome");
        event.handlingStatus = rs.getString("handling_status");
        event.confidence = nullableDouble(rs.getObject("confidence"));
        event.message = rs.getString("message");
        event.rawPayload = rs.getString("raw_payload");
        event.labels = rs.getString("labels");
        event.ext = rs.getString("ext");
        event.insertTime = TimeSupport.rfc3339FromClickhouse(rs.getString("zenvis_insert_time"));
        Object zenvisId = rs.getObject("zenvis_id");
        event.zenvisId = zenvisId == null ? null : zenvisId.toString();
        return event;
    }

    private DecisionRecord mapDecision(ResultSet rs) throws SQLException {
        DecisionRecord record = new DecisionRecord();
        record.eventUid = rs.getString("event_uid");
        record.runId = rs.getString("run_id");
        record.sourceId = rs.getString("source_id");
        record.eventTime = TimeSupport.rfc3339FromClickhouse(rs.getString("event_time"));
        record.receivedAt = TimeSupport.rfc3339FromClickhouse(rs.getString("received_at"));
        record.handlingStatus = rs.getString("handling_status");
        record.fingerprint = rs.getString("fingerprint");
        record.staticDecision = rs.getString("static_decision");
        record.staticRuleId = nullableLong(rs.getObject("static_rule_id"));
        record.dynamicRuleId = nullableLong(rs.getObject("dynamic_rule_id"));
        record.clusterId = rs.getString("cluster_id");
        record.resultId = rs.getString("result_id");
        record.decision = rs.getString("decision");
        record.suppressReason = rs.getString("suppress_reason");
        record.lateEvent = rs.getInt("late_event") == 1;
        record.assetId = rs.getString("asset_id");
        record.userName = rs.getString("user_name");
        record.srcIp = rs.getString("src_ip");
        record.dstIp = rs.getString("dst_ip");
        record.severity = rs.getString("severity");
        record.attackStage = rs.getString("attack_stage");
        record.assetCriticality = rs.getString("asset_criticality");
        record.confidence = nullableDouble(rs.getObject("confidence"));
        record.updatedAt = TimeSupport.rfc3339FromClickhouse(rs.getString("updated_at"));
        return record;
    }

    private ResultRecord mapResult(ResultSet rs) throws SQLException {
        ResultRecord record = new ResultRecord();
        record.resultId = rs.getString("result_id");
        record.resultType = rs.getString("result_type");
        record.clusterId = rs.getString("cluster_id");
        record.dynamicRuleId = nullableLong(rs.getObject("dynamic_rule_id"));
        record.representativeEventUid = rs.getString("representative_event_uid");
        record.sourceId = rs.getString("source_id");
        record.sourceName = rs.getString("source_name");
        record.product = rs.getString("product");
        record.vendor = rs.getString("vendor");
        record.logType = rs.getString("log_type");
        record.eventId = rs.getString("event_id");
        record.ruleId = rs.getString("rule_id");
        record.ruleName = rs.getString("rule_name");
        record.category = rs.getString("category");
        record.severity = rs.getString("severity");
        record.attackStage = rs.getString("attack_stage");
        record.srcIp = rs.getString("src_ip");
        record.dstIp = rs.getString("dst_ip");
        record.userName = rs.getString("user_name");
        record.hostName = rs.getString("host_name");
        record.assetId = rs.getString("asset_id");
        record.assetCriticality = rs.getString("asset_criticality");
        record.message = rs.getString("message");
        record.firstEventTime = TimeSupport.rfc3339FromClickhouse(rs.getString("first_event_time"));
        record.lastEventTime = TimeSupport.rfc3339FromClickhouse(rs.getString("last_event_time"));
        record.memberCount = rs.getLong("member_count");
        record.riskScore = rs.getInt("risk_score");
        record.priority = rs.getString("priority");
        record.scoreBreakdown = rs.getString("score_breakdown");
        record.priorityReason = rs.getString("priority_reason");
        record.lateEvent = rs.getInt("late_event") == 1;
        record.detailJson = rs.getString("detail_json");
        record.createdAt = TimeSupport.rfc3339FromClickhouse(rs.getString("created_at"));
        record.updatedAt = TimeSupport.rfc3339FromClickhouse(rs.getString("updated_at"));
        return record;
    }

    private MapSqlParameterSource rangeParams(Instant from, Instant to) {
        return new MapSqlParameterSource()
                .addValue("from", TimeSupport.clickhouseTime(from))
                .addValue("to", TimeSupport.clickhouseTime(to));
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private Integer nullableInt(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    private Long nullableLong(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private Double nullableDouble(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
    }

    private long longValue(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    public record OverviewCounts(long rawEvents, long receivedEvents, long suppressedEvents,
                                 long keptEvents,
                                 long clusterResults, long mergedClusters, long mergedEvents,
                                 long p0Results, long p1Results) {
    }

    public record MergedStats(long mergedClusters, long mergedEvents) {
    }
}
