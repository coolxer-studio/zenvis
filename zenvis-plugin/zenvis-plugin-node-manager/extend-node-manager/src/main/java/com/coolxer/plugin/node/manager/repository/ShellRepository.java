package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.ShellSessionView;
import com.coolxer.plugin.node.manager.util.TimeSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class ShellRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ShellRepository(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String create(long nodeId, String agentSessionId, int cols, int rows, String createBy) {
        String uid = UUID.randomUUID().toString();
        try {
            jdbc.update("INSERT INTO t_nm_shell_session (session_uid, node_id, agent_session_id, cols, terminal_rows, "
                            + "status, create_by, create_time, last_active_time) VALUES (:uid, :nodeId, "
                            + ":agentSessionId, :cols, :rows, 'OPEN', :createBy, UTC_TIMESTAMP(3), "
                            + "UTC_TIMESTAMP(3))",
                    new MapSqlParameterSource()
                            .addValue("uid", uid)
                            .addValue("nodeId", nodeId)
                            .addValue("agentSessionId", agentSessionId)
                            .addValue("cols", cols)
                            .addValue("rows", rows)
                            .addValue("createBy", createBy));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("终端会话数据库当前不可用");
        }
        return uid;
    }

    public Record find(String sessionUid) {
        try {
            List<Record> rows = jdbc.query("SELECT id, session_uid, node_id, agent_session_id, cols, terminal_rows AS `rows`, "
                            + "status, create_by, create_time, last_active_time, close_time "
                            + "FROM t_nm_shell_session WHERE session_uid = :uid",
                    new MapSqlParameterSource("uid", sessionUid),
                    (rs, rowNum) -> new Record(
                            rs.getLong("id"),
                            rs.getString("session_uid"),
                            rs.getLong("node_id"),
                            rs.getString("agent_session_id"),
                            rs.getInt("cols"),
                            rs.getInt("rows"),
                            rs.getString("status"),
                            rs.getString("create_by"),
                            TimeSupport.iso(rs, "create_time"),
                            TimeSupport.iso(rs, "last_active_time"),
                            TimeSupport.iso(rs, "close_time")));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("终端会话数据库当前不可用");
        }
    }

    public void touch(String sessionUid) {
        try {
            jdbc.update("UPDATE t_nm_shell_session SET last_active_time = UTC_TIMESTAMP(3) "
                    + "WHERE session_uid = :uid", new MapSqlParameterSource("uid", sessionUid));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("终端会话数据库当前不可用");
        }
    }

    public void close(String sessionUid) {
        try {
            jdbc.update("UPDATE t_nm_shell_session SET status = 'CLOSED', close_time = UTC_TIMESTAMP(3) "
                    + "WHERE session_uid = :uid AND status = 'OPEN'",
                    new MapSqlParameterSource("uid", sessionUid));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("终端会话数据库当前不可用");
        }
    }

    public List<Record> active() {
        try {
            return jdbc.query("SELECT id, session_uid, node_id, agent_session_id, cols, terminal_rows AS `rows`, status, create_by, "
                            + "create_time, last_active_time, close_time FROM t_nm_shell_session "
                            + "WHERE status = 'OPEN'",
                    new MapSqlParameterSource(),
                    (rs, rowNum) -> new Record(
                            rs.getLong("id"),
                            rs.getString("session_uid"),
                            rs.getLong("node_id"),
                            rs.getString("agent_session_id"),
                            rs.getInt("cols"),
                            rs.getInt("rows"),
                            rs.getString("status"),
                            rs.getString("create_by"),
                            TimeSupport.iso(rs, "create_time"),
                            TimeSupport.iso(rs, "last_active_time"),
                            TimeSupport.iso(rs, "close_time")));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("终端会话数据库当前不可用");
        }
    }

    public int cleanup(Instant cutoff) {
        try {
            return jdbc.update("DELETE FROM t_nm_shell_session WHERE create_time < :cutoff",
                    new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("终端会话数据库当前不可用");
        }
    }

    public record Record(long id, String sessionUid, long nodeId, String agentSessionId, int cols, int rows,
                         String status, String createBy, String createTime, String lastActiveTime,
                         String closeTime) {
    }
}
