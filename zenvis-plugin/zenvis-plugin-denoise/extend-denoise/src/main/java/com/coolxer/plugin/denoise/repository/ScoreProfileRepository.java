package com.coolxer.plugin.denoise.repository;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.model.EngineModels.ScoreProfileRecord;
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
import java.util.List;

@Component
public class ScoreProfileRepository {

    private static final String COLUMNS =
            "id, name, description, active, weights, mappings, thresholds, create_time, update_time";

    private final NamedParameterJdbcTemplate jdbc;

    public ScoreProfileRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ScoreProfileRecord> list(int limit, int offset) {
        try {
            return jdbc.query(
                    "SELECT " + COLUMNS + " FROM t_denoise_score_profile"
                            + " ORDER BY active DESC, update_time DESC, id DESC LIMIT :limit OFFSET :offset",
                    new MapSqlParameterSource().addValue("limit", limit).addValue("offset", offset),
                    (rs, rowNum) -> map(rs));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("评分 Profile 数据库当前不可用");
        }
    }

    public long count() {
        try {
            Long value = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM t_denoise_score_profile",
                    new MapSqlParameterSource(), Long.class);
            return value == null ? 0L : value;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("评分 Profile 数据库当前不可用");
        }
    }

    public ScoreProfileRecord findById(long id) {
        try {
            List<ScoreProfileRecord> rows = jdbc.query(
                    "SELECT " + COLUMNS + " FROM t_denoise_score_profile WHERE id = :id",
                    new MapSqlParameterSource("id", id),
                    (rs, rowNum) -> map(rs));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("评分 Profile 数据库当前不可用");
        }
    }

    public ScoreProfileRecord active() {
        try {
            List<ScoreProfileRecord> rows = jdbc.query(
                    "SELECT " + COLUMNS + " FROM t_denoise_score_profile WHERE active = 1"
                            + " ORDER BY update_time DESC, id DESC LIMIT 1",
                    new MapSqlParameterSource(),
                    (rs, rowNum) -> map(rs));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("评分 Profile 数据库当前不可用");
        }
    }

    public ScoreProfileRecord insert(ScoreProfileRecord record, String operator) {
        try {
            KeyHolder keyHolder = new GeneratedKeyHolder();
            jdbc.getJdbcTemplate().update(connection -> {
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO t_denoise_score_profile (name, description, active, weights, "
                                + "mappings, thresholds, created_by, updated_by, create_time, update_time) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))",
                        Statement.RETURN_GENERATED_KEYS);
                statement.setString(1, record.name);
                statement.setString(2, record.description);
                statement.setInt(3, record.active ? 1 : 0);
                statement.setString(4, record.weights);
                statement.setString(5, record.mappings);
                statement.setString(6, record.thresholds);
                statement.setString(7, operator);
                statement.setString(8, operator);
                return statement;
            }, keyHolder);
            Number key = keyHolder.getKey();
            if (key == null) {
                throw ApiException.unavailable("评分 Profile 创建后未返回主键");
            }
            return findById(key.longValue());
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("评分 Profile 数据库当前不可用");
        }
    }

    public ScoreProfileRecord update(long id, ScoreProfileRecord record, String operator) {
        try {
            int affected = jdbc.update(
                    "UPDATE t_denoise_score_profile SET name = :name, description = :description, "
                            + "weights = :weights, mappings = :mappings, thresholds = :thresholds, "
                            + "updated_by = :operator, update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                    new MapSqlParameterSource()
                            .addValue("id", id)
                            .addValue("name", record.name)
                            .addValue("description", record.description)
                            .addValue("weights", record.weights)
                            .addValue("mappings", record.mappings)
                            .addValue("thresholds", record.thresholds)
                            .addValue("operator", operator));
            return affected == 0 ? null : findById(id);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("评分 Profile 数据库当前不可用");
        }
    }

    public boolean activate(long id, String operator) {
        try {
            jdbc.update("UPDATE t_denoise_score_profile SET active = 0, updated_by = :operator, "
                            + "update_time = UTC_TIMESTAMP(3) WHERE active = 1 AND id <> :id",
                    new MapSqlParameterSource().addValue("id", id).addValue("operator", operator));
            return jdbc.update("UPDATE t_denoise_score_profile SET active = 1, updated_by = :operator, "
                            + "update_time = UTC_TIMESTAMP(3) WHERE id = :id",
                    new MapSqlParameterSource().addValue("id", id).addValue("operator", operator)) > 0;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("评分 Profile 数据库当前不可用");
        }
    }

    public boolean delete(long id, String operator) {
        try {
            ScoreProfileRecord current = findById(id);
            if (current == null) {
                return false;
            }
            if (current.active) {
                throw ApiException.conflict("ACTIVE 评分 Profile 不能删除，请先激活其他 Profile");
            }
            return jdbc.update("DELETE FROM t_denoise_score_profile WHERE id = :id AND active = 0",
                    new MapSqlParameterSource().addValue("id", id)) > 0;
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("评分 Profile 数据库当前不可用");
        }
    }

    private ScoreProfileRecord map(java.sql.ResultSet rs) throws java.sql.SQLException {
        ScoreProfileRecord record = new ScoreProfileRecord();
        record.id = rs.getLong("id");
        record.name = rs.getString("name");
        record.description = rs.getString("description");
        record.active = rs.getBoolean("active");
        record.weights = rs.getString("weights");
        record.mappings = rs.getString("mappings");
        record.thresholds = rs.getString("thresholds");
        record.createTime = TimeSupport.rfc3339FromMysql(rs.getString("create_time"));
        record.updateTime = TimeSupport.rfc3339FromMysql(rs.getString("update_time"));
        return record;
    }
}
