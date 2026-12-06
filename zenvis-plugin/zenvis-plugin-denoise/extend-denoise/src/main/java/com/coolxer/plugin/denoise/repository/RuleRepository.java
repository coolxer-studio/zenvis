package com.coolxer.plugin.denoise.repository;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.model.EngineModels.RuleRecord;
import com.coolxer.plugin.denoise.util.TimeSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

@Component
public class RuleRepository {

    private static final String COLUMNS =
            "id, stage, rule_type, name, description, conditions, rule_config, priority, window_seconds, "
                    + "group_by, enabled, permanent, expires_at, revoked_at, create_time, update_time";

    private static final String STATUS_EXPRESSION =
            "CASE WHEN revoked_at IS NOT NULL THEN 'REVOKED' "
                    + "WHEN permanent = 0 AND expires_at IS NOT NULL "
                    + "AND expires_at <= UTC_TIMESTAMP(3) THEN 'EXPIRED' "
                    + "WHEN enabled = 0 THEN 'DISABLED' ELSE 'ACTIVE' END";

    private final NamedParameterJdbcTemplate jdbc;

    public RuleRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<RuleRecord> list(String stage, String ruleType, Boolean enabled, String status,
                                 String keyword, int limit, int offset) {
        try {
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("stage", blankToNull(stage))
                    .addValue("ruleType", blankToNull(ruleType))
                    .addValue("enabled", enabled)
                    .addValue("status", blankToNull(status))
                    .addValue("keyword", keyword == null ? null : "%" + escapeLike(keyword.trim()) + "%")
                    .addValue("limit", limit)
                    .addValue("offset", offset);
            String where = " WHERE deleted = 0"
                    + " AND (:stage IS NULL OR stage = :stage)"
                    + " AND (:ruleType IS NULL OR rule_type = :ruleType)"
                    + " AND (:enabled IS NULL OR enabled = :enabled)"
                    + " AND (:status IS NULL OR " + STATUS_EXPRESSION + " = :status)"
                    + " AND (:keyword IS NULL OR name LIKE :keyword ESCAPE '!' OR description LIKE :keyword ESCAPE '!')";
            return jdbc.query("SELECT " + COLUMNS + " FROM t_denoise_rule" + where
                    + " ORDER BY stage ASC, rule_type ASC, priority ASC, id ASC"
                    + " LIMIT :limit OFFSET :offset", params, (rs, rowNum) -> map(rs));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("规则数据库当前不可用");
        }
    }

    public long count(String stage, String ruleType, Boolean enabled, String status, String keyword) {
        try {
            MapSqlParameterSource params = new MapSqlParameterSource()
                    .addValue("stage", blankToNull(stage))
                    .addValue("ruleType", blankToNull(ruleType))
                    .addValue("enabled", enabled)
                    .addValue("status", blankToNull(status))
                    .addValue("keyword", keyword == null ? null : "%" + escapeLike(keyword.trim()) + "%");
            String where = " WHERE deleted = 0"
                    + " AND (:stage IS NULL OR stage = :stage)"
                    + " AND (:ruleType IS NULL OR rule_type = :ruleType)"
                    + " AND (:enabled IS NULL OR enabled = :enabled)"
                    + " AND (:status IS NULL OR " + STATUS_EXPRESSION + " = :status)"
                    + " AND (:keyword IS NULL OR name LIKE :keyword ESCAPE '!' OR description LIKE :keyword ESCAPE '!')";
            Long value = jdbc.queryForObject("SELECT COUNT(*) FROM t_denoise_rule" + where, params, Long.class);
            return value == null ? 0L : value;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("规则数据库当前不可用");
        }
    }

    public RuleRecord findById(long id) {
        try {
            List<RuleRecord> rows = jdbc.query(
                    "SELECT " + COLUMNS + " FROM t_denoise_rule WHERE id = :id AND deleted = 0",
                    new MapSqlParameterSource("id", id),
                    (rs, rowNum) -> map(rs));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("规则数据库当前不可用");
        }
    }

    public List<RuleRecord> listEnabled(String stage) {
        try {
            return jdbc.query(
                    "SELECT " + COLUMNS + " FROM t_denoise_rule"
                            + " WHERE deleted = 0 AND enabled = 1 AND stage = :stage"
                            + " AND revoked_at IS NULL"
                            + " AND (permanent = 1 OR (expires_at IS NOT NULL AND expires_at > UTC_TIMESTAMP(3)))"
                            + " ORDER BY priority ASC, id ASC",
                    new MapSqlParameterSource("stage", stage),
                    (rs, rowNum) -> map(rs));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("规则数据库当前不可用");
        }
    }

    public RuleRecord insert(RuleRecord record, String operator) {
        try {
            KeyHolder keyHolder = new GeneratedKeyHolder();
            jdbc.getJdbcTemplate().update(connection -> {
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO t_denoise_rule (stage, rule_type, name, description, conditions, rule_config, "
                                + "priority, window_seconds, group_by, enabled, permanent, expires_at, action, "
                                + "deleted, created_by, updated_by, create_time, update_time) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))",
                        Statement.RETURN_GENERATED_KEYS);
                statement.setString(1, record.stage);
                statement.setString(2, record.ruleType);
                statement.setString(3, record.name);
                statement.setString(4, record.description);
                statement.setString(5, record.conditions);
                statement.setString(6, record.ruleConfig);
                statement.setInt(7, record.priority);
                setNullableInt(statement, 8, record.windowSeconds);
                statement.setString(9, record.groupBy);
                statement.setInt(10, record.enabled ? 1 : 0);
                statement.setInt(11, record.permanent ? 1 : 0);
                if (record.permanent || record.expiresAt == null || record.expiresAt.isBlank()) {
                    statement.setNull(12, java.sql.Types.TIMESTAMP);
                } else {
                    statement.setString(12, TimeSupport.mysqlUtc(record.expiresAt));
                }
                statement.setString(13, action(record));
                statement.setString(14, operator);
                statement.setString(15, operator);
                return statement;
            }, keyHolder);
            Number key = keyHolder.getKey();
            if (key == null) {
                throw ApiException.unavailable("规则创建后未返回主键");
            }
            return findById(key.longValue());
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("规则数据库当前不可用");
        }
    }

    public RuleRecord update(long id, RuleRecord record, String operator) {
        try {
            int affected = jdbc.update(
                    "UPDATE t_denoise_rule SET stage = :stage, rule_type = :ruleType, name = :name, "
                            + "description = :description, conditions = :conditions, rule_config = :ruleConfig, "
                            + "priority = :priority, "
                            + "window_seconds = :windowSeconds, group_by = :groupBy, enabled = :enabled, "
                            + "permanent = :permanent, expires_at = :expiresAt, "
                            + "action = :action, updated_by = :operator, update_time = UTC_TIMESTAMP(3) "
                            + "WHERE id = :id AND deleted = 0",
                    new MapSqlParameterSource()
                            .addValue("id", id)
                            .addValue("stage", record.stage)
                            .addValue("ruleType", record.ruleType)
                            .addValue("name", record.name)
                            .addValue("description", record.description)
                            .addValue("conditions", record.conditions)
                            .addValue("ruleConfig", record.ruleConfig)
                            .addValue("priority", record.priority)
                            .addValue("windowSeconds", record.windowSeconds)
                            .addValue("groupBy", record.groupBy)
                            .addValue("enabled", record.enabled ? 1 : 0)
                            .addValue("permanent", record.permanent ? 1 : 0)
                            .addValue("expiresAt", record.permanent || record.expiresAt == null
                                    || record.expiresAt.isBlank() ? null
                                    : TimeSupport.mysqlUtc(record.expiresAt))
                            .addValue("action", action(record))
                            .addValue("operator", operator));
            return affected == 0 ? null : findById(id);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("规则数据库当前不可用");
        }
    }

    public boolean setEnabled(long id, boolean enabled, String operator) {
        try {
            return jdbc.update(
                    "UPDATE t_denoise_rule SET enabled = :enabled, updated_by = :operator, "
                            + "update_time = UTC_TIMESTAMP(3) "
                            + "WHERE id = :id AND deleted = 0 AND revoked_at IS NULL",
                    new MapSqlParameterSource()
                            .addValue("id", id)
                            .addValue("enabled", enabled ? 1 : 0)
                            .addValue("operator", operator)) > 0;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("规则数据库当前不可用");
        }
    }

    public boolean reorder(long id, int priority, String operator) {
        try {
            return jdbc.update(
                    "UPDATE t_denoise_rule SET priority = :priority, updated_by = :operator, "
                            + "update_time = UTC_TIMESTAMP(3) "
                            + "WHERE id = :id AND deleted = 0 AND revoked_at IS NULL",
                    new MapSqlParameterSource()
                            .addValue("id", id)
                            .addValue("priority", priority)
                            .addValue("operator", operator)) > 0;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("规则数据库当前不可用");
        }
    }

    public boolean softDelete(long id, String operator) {
        try {
            return jdbc.update(
                    "UPDATE t_denoise_rule SET deleted = 1, enabled = 0, updated_by = :operator, "
                            + "update_time = UTC_TIMESTAMP(3) WHERE id = :id AND deleted = 0",
                    new MapSqlParameterSource()
                            .addValue("id", id)
                            .addValue("operator", operator)) > 0;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("规则数据库当前不可用");
        }
    }

    public boolean revoke(long id, String operator) {
        try {
            return jdbc.update(
                    "UPDATE t_denoise_rule SET enabled = 0, revoked_by = :operator, "
                            + "revoked_at = UTC_TIMESTAMP(3), updated_by = :operator, "
                            + "update_time = UTC_TIMESTAMP(3) "
                            + "WHERE id = :id AND deleted = 0 AND revoked_at IS NULL "
                            + "AND stage = 'STATIC'",
                    new MapSqlParameterSource()
                            .addValue("id", id)
                            .addValue("operator", operator)) > 0;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("规则数据库当前不可用");
        }
    }

    private String action(RuleRecord record) {
        return switch (record.ruleType) {
            case "WHITELIST_SOURCE", "WHITELIST_IP", "WHITELIST_HOST",
                    "WHITELIST_ACCOUNT", "WHITELIST_RULE", "WHITELIST_EVENT",
                    "WHITELIST_FINGERPRINT", "WHITELIST_EVENT_UID", "WHITELIST_CUSTOM" -> "SUPPRESS";
            default -> "MERGE";
        };
    }

    private RuleRecord map(java.sql.ResultSet rs) throws java.sql.SQLException {
        RuleRecord record = new RuleRecord();
        record.id = rs.getLong("id");
        record.stage = rs.getString("stage");
        record.ruleType = rs.getString("rule_type");
        record.name = rs.getString("name");
        record.description = rs.getString("description");
        record.conditions = rs.getString("conditions");
        record.ruleConfig = rs.getString("rule_config");
        record.priority = rs.getInt("priority");
        int window = rs.getInt("window_seconds");
        record.windowSeconds = rs.wasNull() ? null : window;
        record.groupBy = rs.getString("group_by");
        record.enabled = rs.getBoolean("enabled");
        record.permanent = rs.getBoolean("permanent");
        record.expiresAt = TimeSupport.rfc3339FromMysql(rs.getString("expires_at"));
        record.revokedAt = TimeSupport.rfc3339FromMysql(rs.getString("revoked_at"));
        record.createTime = TimeSupport.rfc3339FromMysql(rs.getString("create_time"));
        record.updateTime = TimeSupport.rfc3339FromMysql(rs.getString("update_time"));
        return record;
    }

    private void setNullableInt(PreparedStatement statement, int index, Integer value)
            throws java.sql.SQLException {
        if (value == null) {
            statement.setNull(index, java.sql.Types.INTEGER);
        } else {
            statement.setInt(index, value);
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
