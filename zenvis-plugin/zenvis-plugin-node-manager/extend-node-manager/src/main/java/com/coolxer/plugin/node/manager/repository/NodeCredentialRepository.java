package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.util.Ed25519Keys;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class NodeCredentialRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public NodeCredentialRepository(
            @Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Ed25519Keys signer(long nodeId) {
        try {
            List<String> seeds = jdbc.query(
                    "SELECT seed_base64 FROM t_nm_node_credential WHERE node_id = :nodeId",
                    new MapSqlParameterSource("nodeId", nodeId),
                    (rs, rowNum) -> rs.getString(1));
            if (seeds.isEmpty()) {
                return null;
            }
            return Ed25519Keys.fromSeedBase64(seeds.get(0));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点凭据数据库当前不可用");
        }
    }

    public String keyId(long nodeId) {
        try {
            List<String> keyIds = jdbc.query(
                    "SELECT key_id FROM t_nm_node_credential WHERE node_id = :nodeId",
                    new MapSqlParameterSource("nodeId", nodeId),
                    (rs, rowNum) -> rs.getString(1));
            return keyIds.isEmpty() ? null : keyIds.get(0);
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点凭据数据库当前不可用");
        }
    }

    public void save(long nodeId, Ed25519Keys keys) {
        try {
            jdbc.update("INSERT INTO t_nm_node_credential (node_id, key_id, seed_base64, create_time, update_time) "
                            + "VALUES (:nodeId, :keyId, :seed, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)) "
                            + "ON DUPLICATE KEY UPDATE key_id = :keyId, seed_base64 = :seed, "
                            + "update_time = UTC_TIMESTAMP(3)",
                    new MapSqlParameterSource()
                            .addValue("nodeId", nodeId)
                            .addValue("keyId", keys.keyId())
                            .addValue("seed", keys.seedBase64()));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点凭据数据库当前不可用");
        }
    }

    public void delete(long nodeId) {
        try {
            jdbc.update("DELETE FROM t_nm_node_credential WHERE node_id = :nodeId",
                    new MapSqlParameterSource("nodeId", nodeId));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("节点凭据数据库当前不可用");
        }
    }
}
