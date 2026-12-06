package com.coolxer.plugin.denoise.repository;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.util.TimeSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class AuditRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public AuditRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String action, String targetType, String targetId, String operatorId,
                       String operatorName, String source, String beforeJson, String afterJson,
                       String detail) {
        try {
            jdbc.update(
                    "INSERT INTO t_denoise_audit (action, target_type, target_id, operator_id, "
                            + "operator_name, source, before_json, after_json, detail, create_time) "
                            + "VALUES (:action, :targetType, :targetId, :operatorId, :operatorName, "
                            + ":source, :beforeJson, :afterJson, :detail, UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("action", action)
                            .addValue("targetType", targetType)
                            .addValue("targetId", targetId == null ? "" : targetId)
                            .addValue("operatorId", operatorId)
                            .addValue("operatorName", operatorName)
                            .addValue("source", source)
                            .addValue("beforeJson", beforeJson)
                            .addValue("afterJson", afterJson)
                            .addValue("detail", detail == null ? null
                                    : (detail.length() > 1000 ? detail.substring(0, 1000) : detail)));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("审计数据库当前不可用");
        }
    }

    public int cleanup(int retentionDays) {
        try {
            Instant cutoff = Instant.now().minusSeconds(retentionDays * 86400L);
            return jdbc.update("DELETE FROM t_denoise_audit WHERE create_time < :cutoff",
                    new MapSqlParameterSource("cutoff", TimeSupport.mysqlUtc(cutoff)));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("审计数据库当前不可用");
        }
    }
}
