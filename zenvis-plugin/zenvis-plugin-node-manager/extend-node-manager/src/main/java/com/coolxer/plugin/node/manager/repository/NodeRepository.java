package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.ClusterSummary;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeUpsert;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import com.coolxer.plugin.node.manager.model.ApiModels.TagView;
import com.coolxer.plugin.node.manager.util.JsonSupport;
import com.coolxer.plugin.node.manager.util.TimeSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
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
public class NodeRepository {

    private static final String COLUMNS = "n.id, n.node_uid, n.agent_id, n.name, n.node_type, n.agent_url, "
            + "n.group_id, g.name AS group_name, n.status, n.enabled, n.tls_skip_verify, "
            + "n.last_success_time, n.last_error, n.os, n.arch, n.agent_version, n.hostname, n.platform, "
            + "n.ip_address, n.ip_addresses, n.cpu_cores, n.uptime_seconds, n.cpu_percent, "
            + "n.memory_total_bytes, n.memory_used_bytes, n.memory_percent, "
            + "n.disk_total_bytes, n.disk_used_bytes, n.disk_percent, n.create_by, "
            + "n.create_time, n.update_time, c.key_id AS signing_key_id, "
            + "CASE WHEN c.key_id IS NULL THEN FALSE ELSE TRUE END AS signing_configured";
    private static final String FROM = " FROM t_nm_node n LEFT JOIN t_nm_group g ON g.id = n.group_id "
            + "LEFT JOIN t_nm_node_credential c ON c.node_id = n.id";

    private final NamedParameterJdbcTemplate jdbc;

    public NodeRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<NodeView> list(String keyword, String status, Long groupId, List<Long> tagIds,
                               Boolean enabled, int page, int perPage) {
        int safePage = Math.max(1, page);
        int safePerPage = Math.max(1, Math.min(500, perPage));
        String where = " WHERE (:keyword IS NULL OR n.name LIKE :keyword OR n.agent_id LIKE :keyword "
                + "OR n.agent_url LIKE :keyword OR n.hostname LIKE :keyword) "
                + "AND (:status IS NULL OR n.status = :status) "
                + "AND (:groupId IS NULL OR n.group_id = :groupId) "
                + "AND (:tagFilter = FALSE OR EXISTS (SELECT 1 FROM t_nm_node_tag nt "
                + "WHERE nt.node_id = n.id AND nt.tag_id IN (:tagIds))) "
                + "AND (:enabled IS NULL OR n.enabled = :enabled)";
        MapSqlParameterSource params = params(keyword, status, groupId, tagIds, enabled)
                .addValue("limit", safePerPage)
                .addValue("offset", (safePage - 1) * safePerPage);
        try {
            return jdbc.query("SELECT " + COLUMNS + FROM + where
                            + " ORDER BY n.update_time DESC, n.id DESC LIMIT :limit OFFSET :offset",
                    params, (rs, rowNum) -> appendTags(mapNode(rs)));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public long count(String keyword, String status, Long groupId, List<Long> tagIds, Boolean enabled) {
        String where = " WHERE (:keyword IS NULL OR n.name LIKE :keyword OR n.agent_id LIKE :keyword "
                + "OR n.agent_url LIKE :keyword OR n.hostname LIKE :keyword) "
                + "AND (:status IS NULL OR n.status = :status) "
                + "AND (:groupId IS NULL OR n.group_id = :groupId) "
                + "AND (:tagFilter = FALSE OR EXISTS (SELECT 1 FROM t_nm_node_tag nt "
                + "WHERE nt.node_id = n.id AND nt.tag_id IN (:tagIds))) "
                + "AND (:enabled IS NULL OR n.enabled = :enabled)";
        try {
            Long value = jdbc.queryForObject("SELECT COUNT(*)" + FROM + where,
                    params(keyword, status, groupId, tagIds, enabled), Long.class);
            return value == null ? 0 : value;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public NodeView find(long id) {
        try {
            List<NodeView> rows = jdbc.query("SELECT " + COLUMNS + FROM + " WHERE n.id = :id",
                    new MapSqlParameterSource("id", id), (rs, rowNum) -> appendTags(mapNode(rs)));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public NodeView findByAgentId(String agentId) {
        try {
            List<NodeView> rows = jdbc.query("SELECT " + COLUMNS + FROM + " WHERE n.agent_id = :agentId",
                    new MapSqlParameterSource("agentId", agentId), (rs, rowNum) -> appendTags(mapNode(rs)));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public List<NodeView> allEnabled() {
        try {
            return jdbc.query("SELECT " + COLUMNS + FROM + " WHERE n.enabled = 1 ORDER BY n.id",
                    new MapSqlParameterSource(), (rs, rowNum) -> appendTags(mapNode(rs)));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public List<NodeView> byIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        try {
            return jdbc.query("SELECT " + COLUMNS + FROM + " WHERE n.id IN (:ids) ORDER BY n.id",
                    new MapSqlParameterSource("ids", ids), (rs, rowNum) -> appendTags(mapNode(rs)));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public List<NodeView> byTag(long tagId) {
        try {
            List<Long> ids = jdbc.query("SELECT node_id FROM t_nm_node_tag WHERE tag_id = :tagId",
                    new MapSqlParameterSource("tagId", tagId), (rs, rowNum) -> rs.getLong(1));
            return byIds(ids);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public List<Long> groupNodeIds(long groupId) {
        try {
            return jdbc.query("SELECT id FROM t_nm_node WHERE group_id = :groupId ORDER BY id",
                    new MapSqlParameterSource("groupId", groupId), (rs, rowNum) -> rs.getLong(1));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public long create(NodeUpsert request, String operator) {
        String uid = UUID.randomUUID().toString();
        KeyHolder holder = new GeneratedKeyHolder();
        try {
            jdbc.update("INSERT INTO t_nm_node (node_uid, agent_id, name, node_type, agent_url, group_id, "
                            + "status, enabled, tls_skip_verify, create_by, create_time, update_time) "
                            + "VALUES (:uid, :agentId, :name, :nodeType, :agentUrl, :groupId, 'UNKNOWN', "
                            + ":enabled, :tlsSkip, :operator, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("uid", uid)
                            .addValue("agentId", trim(request.agentId()))
                            .addValue("name", trim(request.name()))
                            .addValue("nodeType", request.nodeType() == null ? "HOST" : request.nodeType())
                            .addValue("agentUrl", trim(request.agentUrl()))
                            .addValue("groupId", request.groupId())
                            .addValue("enabled", request.enabled() == null || request.enabled())
                            .addValue("tlsSkip", request.tlsSkipVerify() != null && request.tlsSkipVerify())
                            .addValue("operator", operator),
                    holder, new String[]{"id"});
        } catch (DuplicateKeyException exception) {
            throw ApiException.conflict("agent_id 已存在");
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
        long id = holder.getKey() == null ? 0 : holder.getKey().longValue();
        replaceTags(id, request.tagIds());
        return id;
    }

    public void update(long id, NodeUpsert request) {
        if (find(id) == null) {
            throw ApiException.notFound("节点不存在");
        }
        try {
            jdbc.update("UPDATE t_nm_node SET agent_id = :agentId, name = :name, node_type = :nodeType, "
                            + "agent_url = :agentUrl, group_id = :groupId, enabled = :enabled, "
                            + "tls_skip_verify = :tlsSkip, update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                    new MapSqlParameterSource()
                            .addValue("id", id)
                            .addValue("agentId", trim(request.agentId()))
                            .addValue("name", trim(request.name()))
                            .addValue("nodeType", request.nodeType() == null ? "HOST" : request.nodeType())
                            .addValue("agentUrl", trim(request.agentUrl()))
                            .addValue("groupId", request.groupId())
                            .addValue("enabled", request.enabled() == null || request.enabled())
                            .addValue("tlsSkip", request.tlsSkipVerify() != null && request.tlsSkipVerify()));
        } catch (DuplicateKeyException exception) {
            throw ApiException.conflict("agent_id 已存在");
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
        if (request.tagIds() != null) {
            replaceTags(id, request.tagIds());
        }
    }

    public void delete(long id) {
        try {
            jdbc.update("DELETE FROM t_nm_node_tag WHERE node_id = :id", new MapSqlParameterSource("id", id));
            int changed = jdbc.update("DELETE FROM t_nm_node WHERE id = :id", new MapSqlParameterSource("id", id));
            if (changed == 0) {
                throw ApiException.notFound("节点不存在");
            }
        } catch (ApiException exception) {
            throw exception;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public void markOnline(long id, Map<String, Object> health, Map<String, Object> metrics) {
        try {
            jdbc.update("UPDATE t_nm_node SET status = 'ONLINE', last_success_time = UTC_TIMESTAMP(3), "
                            + "last_error = NULL, os = :os, arch = :arch, agent_version = :version, "
                            + "hostname = :hostname, platform = :platform, ip_address = :ipAddress, "
                            + "ip_addresses = :ipAddresses, cpu_cores = :cpuCores, uptime_seconds = :uptime, "
                            + "cpu_percent = :cpu, memory_percent = :memory, disk_percent = :disk, "
                            + "memory_total_bytes = :memoryTotal, memory_used_bytes = :memoryUsed, "
                            + "disk_total_bytes = :diskTotal, disk_used_bytes = :diskUsed, "
                            + "update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                    new MapSqlParameterSource()
                            .addValue("id", id)
                            .addValue("os", string(metrics.get("os"), string(health.get("os"), null)))
                            .addValue("arch", string(metrics.get("arch"), string(health.get("arch"), null)))
                            .addValue("version", string(health.get("agent_version"), null))
                            .addValue("hostname", string(metrics.get("hostname"), string(health.get("hostname"), null)))
                            .addValue("platform", string(metrics.get("platform"), null))
                            .addValue("ipAddress", string(metrics.get("ip_address"),
                                    string(health.get("ip_address"), null)))
                            .addValue("ipAddresses", listJson(metrics.containsKey("ip_addresses")
                                    ? metrics.get("ip_addresses") : health.get("ip_addresses")))
                            .addValue("cpuCores", number(metrics.get("cpu_cores")))
                            .addValue("uptime", number(metrics.get("uptime_seconds")))
                            .addValue("cpu", decimal(metrics.get("cpu_percent")))
                            .addValue("memory", decimal(metrics.get("memory_percent")))
                            .addValue("disk", decimal(metrics.get("disk_percent")))
                            .addValue("memoryTotal", number(metrics.get("memory_total_bytes")))
                            .addValue("memoryUsed", number(metrics.get("memory_used_bytes")))
                            .addValue("diskTotal", number(metrics.get("disk_total_bytes")))
                            .addValue("diskUsed", number(metrics.get("disk_used_bytes"))));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public void markFailure(long id, boolean offline, String error) {
        try {
            jdbc.update("UPDATE t_nm_node SET status = :status, last_error = :error, "
                            + "update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                    new MapSqlParameterSource()
                            .addValue("id", id)
                            .addValue("status", offline ? "OFFLINE" : "DEGRADED")
                            .addValue("error", error == null ? null
                                    : (error.length() > 1000 ? error.substring(0, 1000) : error)));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public void markDisabled(long id) {
        try {
            jdbc.update("UPDATE t_nm_node SET status = 'DISABLED', update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                    new MapSqlParameterSource("id", id));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public Map<String, Long> statusCounts() {
        Map<String, Long> result = new java.util.HashMap<>();
        try {
            jdbc.query("SELECT status, COUNT(*) AS total FROM t_nm_node GROUP BY status",
                    new MapSqlParameterSource(), rs -> {
                        result.put(rs.getString("status"), rs.getLong("total"));
                    });
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
        return result;
    }

    public long total() {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_node",
                new MapSqlParameterSource(), Long.class);
        return value == null ? 0 : value;
    }

    public long enabledCount() {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM t_nm_node WHERE enabled = 1",
                new MapSqlParameterSource(), Long.class);
        return value == null ? 0 : value;
    }

    public List<String> enabledNodeUids() {
        try {
            return jdbc.query("SELECT node_uid FROM t_nm_node WHERE enabled = 1 ORDER BY id",
                    new MapSqlParameterSource(), (rs, rowNum) -> rs.getString(1));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    public ClusterSummary clusterSummary() {
        try {
            return jdbc.queryForObject("SELECT COUNT(*) AS online_nodes, "
                            + "COALESCE(SUM(cpu_cores), 0) AS total_cores, "
                            + "COALESCE(AVG(cpu_percent), 0) AS avg_cpu_percent, "
                            + "COALESCE(SUM(memory_total_bytes), 0) AS memory_total_bytes, "
                            + "COALESCE(SUM(memory_used_bytes), 0) AS memory_used_bytes, "
                            + "CASE WHEN SUM(memory_total_bytes) > 0 "
                            + "THEN SUM(memory_used_bytes) * 100.0 / SUM(memory_total_bytes) ELSE 0 END AS memory_percent, "
                            + "COALESCE(SUM(disk_total_bytes), 0) AS disk_total_bytes, "
                            + "COALESCE(SUM(disk_used_bytes), 0) AS disk_used_bytes, "
                            + "CASE WHEN SUM(disk_total_bytes) > 0 "
                            + "THEN SUM(disk_used_bytes) * 100.0 / SUM(disk_total_bytes) ELSE 0 END AS disk_percent, "
                            + "MAX(last_success_time) AS last_sample_time "
                            + "FROM t_nm_node WHERE enabled = 1 AND status = 'ONLINE'",
                    new MapSqlParameterSource(),
                    (rs, rowNum) -> new ClusterSummary(
                            rs.getLong("online_nodes"),
                            rs.getLong("total_cores"),
                            rs.getDouble("avg_cpu_percent"),
                            rs.getLong("memory_total_bytes"),
                            rs.getLong("memory_used_bytes"),
                            rs.getDouble("memory_percent"),
                            rs.getLong("disk_total_bytes"),
                            rs.getLong("disk_used_bytes"),
                            rs.getDouble("disk_percent"),
                            TimeSupport.iso(rs, "last_sample_time")));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    private void replaceTags(long nodeId, List<Long> tagIds) {
        try {
            jdbc.update("DELETE FROM t_nm_node_tag WHERE node_id = :nodeId",
                    new MapSqlParameterSource("nodeId", nodeId));
            if (tagIds != null) {
                for (Long tagId : tagIds) {
                    if (tagId != null) {
                        jdbc.update("INSERT INTO t_nm_node_tag (node_id, tag_id) VALUES (:nodeId, :tagId)",
                                new MapSqlParameterSource().addValue("nodeId", nodeId).addValue("tagId", tagId));
                    }
                }
            }
        } catch (DuplicateKeyException ignored) {
            // Duplicate tag ids are harmless.
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点数据库当前不可用");
        }
    }

    private NodeView appendTags(NodeView node) {
        List<TagView> tags = jdbc.query("SELECT t.id, t.name, t.color, t.description FROM t_nm_tag t "
                        + "JOIN t_nm_node_tag nt ON nt.tag_id = t.id WHERE nt.node_id = :nodeId ORDER BY t.name",
                new MapSqlParameterSource("nodeId", node.id()),
                (rs, rowNum) -> new TagView(rs.getLong("id"), rs.getString("name"),
                        rs.getString("color"), rs.getString("description")));
        return new NodeView(node.id(), node.nodeUid(), node.agentId(), node.name(), node.nodeType(),
                node.agentUrl(), node.groupId(), node.groupName(), node.status(), node.enabled(),
                node.tlsSkipVerify(), node.lastSuccessTime(), node.lastError(), node.os(), node.arch(),
                node.agentVersion(), node.hostname(), node.platform(), node.ipAddress(), node.ipAddresses(),
                node.cpuCores(), node.uptimeSeconds(), node.cpuPercent(), node.memoryTotalBytes(),
                node.memoryUsedBytes(), node.memoryPercent(), node.diskTotalBytes(), node.diskUsedBytes(),
                node.diskPercent(), tags, node.createBy(),
                node.createTime(), node.updateTime(), node.signingKeyId(), node.signingConfigured());
    }

    private NodeView mapNode(ResultSet rs) throws SQLException {
        Double cpu = nullableDouble(rs, "cpu_percent");
        Double memory = nullableDouble(rs, "memory_percent");
        Double disk = nullableDouble(rs, "disk_percent");
        return new NodeView(
                rs.getLong("id"),
                rs.getString("node_uid"),
                rs.getString("agent_id"),
                rs.getString("name"),
                rs.getString("node_type"),
                rs.getString("agent_url"),
                (Long) rs.getObject("group_id"),
                rs.getString("group_name"),
                rs.getString("status"),
                rs.getBoolean("enabled"),
                rs.getBoolean("tls_skip_verify"),
                TimeSupport.iso(rs, "last_success_time"),
                rs.getString("last_error"),
                rs.getString("os"),
                rs.getString("arch"),
                rs.getString("agent_version"),
                rs.getString("hostname"),
                rs.getString("platform"),
                rs.getString("ip_address"),
                stringList(rs.getString("ip_addresses")),
                rs.getInt("cpu_cores"),
                rs.getLong("uptime_seconds"),
                cpu,
                rs.getLong("memory_total_bytes"),
                rs.getLong("memory_used_bytes"),
                memory,
                rs.getLong("disk_total_bytes"),
                rs.getLong("disk_used_bytes"),
                disk,
                List.of(),
                rs.getString("create_by"),
                TimeSupport.iso(rs, "create_time"),
                TimeSupport.iso(rs, "update_time"),
                rs.getString("signing_key_id"),
                rs.getBoolean("signing_configured"));
    }

    private MapSqlParameterSource params(String keyword, String status, Long groupId, List<Long> tagIds,
                                         Boolean enabled) {
        boolean hasTags = tagIds != null && !tagIds.isEmpty();
        return new MapSqlParameterSource()
                .addValue("keyword", keyword == null || keyword.isBlank() ? null : "%" + keyword.trim() + "%")
                .addValue("status", status == null || status.isBlank() ? null : status.trim())
                .addValue("groupId", groupId)
                .addValue("tagFilter", hasTags)
                .addValue("tagIds", hasTags ? tagIds : List.of(-1L))
                .addValue("enabled", enabled);
    }

    private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    private static String string(Object value, String fallback) {
        return value == null ? fallback : String.valueOf(value);
    }

    private static long number(Object value) {
        return value instanceof Number number ? number.longValue()
                : value == null ? 0 : Long.parseLong(String.valueOf(value));
    }

    private static Double decimal(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof Number number ? number.doubleValue() : Double.parseDouble(String.valueOf(value));
    }

    private static List<String> stringList(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        try {
            String[] values = JsonSupport.mapper().readValue(value, String[].class);
            return values == null ? List.of() : List.of(values);
        } catch (Exception exception) {
            return List.of();
        }
    }

    private static String listJson(Object value) {
        if (value instanceof List<?> list) {
            return JsonSupport.write(list);
        }
        if (value instanceof String[] values) {
            return JsonSupport.write(List.of(values));
        }
        return null;
    }
}
