package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.SettingsSaveRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.SettingsView;
import com.coolxer.plugin.node.manager.util.TimeSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class SettingsService {

    public static final String ENV_BUCKET = "ZENVIS_NODE_MANAGER_BUCKET";
    public static final String KEY_POLL_INTERVAL = "poll_interval_seconds";
    public static final String KEY_OFFLINE_THRESHOLD = "offline_threshold";
    public static final String KEY_POLL_CONCURRENCY = "poll_concurrency";
    public static final String KEY_TASK_CONCURRENCY = "task_concurrency";
    public static final String KEY_MAX_FILE_BYTES = "max_file_bytes";
    public static final String KEY_CHUNK_BYTES = "chunk_bytes";
    public static final String KEY_PUBLIC_BASE_URL = "public_base_url";

    private final NamedParameterJdbcTemplate jdbc;

    public SettingsService(@Qualifier("pluginMysqlJdbcTemplate") NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public SettingsView view() {
        return new SettingsView(
                intValue(KEY_POLL_INTERVAL, 30),
                intValue(KEY_OFFLINE_THRESHOLD, 3),
                intValue(KEY_POLL_CONCURRENCY, 32),
                intValue(KEY_TASK_CONCURRENCY, 8),
                longValue(KEY_MAX_FILE_BYTES, 5L * 1024 * 1024 * 1024),
                intValue(KEY_CHUNK_BYTES, 8 * 1024 * 1024),
                bucket(),
                publicBaseUrl(),
                30);
    }

    public void save(SettingsSaveRequest request) {
        if (request == null) {
            throw ApiException.badRequest("请求不能为空");
        }
        Map<String, String> values = new LinkedHashMapBuilder()
                .put(KEY_POLL_INTERVAL, request.pollIntervalSeconds(), 10, 3600)
                .put(KEY_OFFLINE_THRESHOLD, request.offlineThreshold(), 1, 60)
                .put(KEY_POLL_CONCURRENCY, request.pollConcurrency(), 1, 128)
                .put(KEY_TASK_CONCURRENCY, request.taskConcurrency(), 1, 32)
                .put(KEY_MAX_FILE_BYTES, request.maxFileBytes(), 1024L * 1024, 5L * 1024 * 1024 * 1024)
                .put(KEY_CHUNK_BYTES, request.chunkBytes(), 1024 * 1024, 64 * 1024 * 1024)
                .build();
        if (request.publicBaseUrl() != null) {
            try {
                String normalized = ExternalBaseUrlResolver.normalizeConfiguredBase(request.publicBaseUrl());
                values.put(KEY_PUBLIC_BASE_URL, normalized == null ? "" : normalized);
            } catch (IllegalArgumentException exception) {
                throw ApiException.badRequest(exception.getMessage());
            }
        }
        try {
            for (Map.Entry<String, String> entry : values.entrySet()) {
                jdbc.update("INSERT INTO t_nm_setting (setting_key, setting_value, update_time) "
                                + "VALUES (:key, :value, UTC_TIMESTAMP(3)) "
                                + "ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), "
                                + "update_time = UTC_TIMESTAMP(3)",
                        new MapSqlParameterSource().addValue("key", entry.getKey())
                                .addValue("value", entry.getValue()));
            }
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("设置数据库当前不可用");
        }
    }

    public String bucket() {
        String value = System.getenv(ENV_BUCKET);
        return value == null || value.isBlank() ? "zenvis-node-manager" : value.trim();
    }

    public String publicBaseUrl() {
        return stringValue(KEY_PUBLIC_BASE_URL, "");
    }

    public int pollInterval() {
        return intValue(KEY_POLL_INTERVAL, 30);
    }

    public int offlineThreshold() {
        return intValue(KEY_OFFLINE_THRESHOLD, 3);
    }

    public int pollConcurrency() {
        return intValue(KEY_POLL_CONCURRENCY, 32);
    }

    public int taskConcurrency() {
        return intValue(KEY_TASK_CONCURRENCY, 8);
    }

    public long maxFileBytes() {
        return longValue(KEY_MAX_FILE_BYTES, 5L * 1024 * 1024 * 1024);
    }

    public int chunkBytes() {
        return intValue(KEY_CHUNK_BYTES, 8 * 1024 * 1024);
    }

    public int intValue(String key, int fallback) {
        long value = longValue(key, fallback);
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value));
    }

    public long longValue(String key, long fallback) {
        try {
            List<String> values = jdbc.query(
                    "SELECT setting_value FROM t_nm_setting WHERE setting_key = :key",
                    new MapSqlParameterSource("key", key),
                    (rs, rowNum) -> rs.getString(1));
            if (values.isEmpty()) {
                return fallback;
            }
            return Long.parseLong(values.get(0));
        } catch (Exception exception) {
            return fallback;
        }
    }

    public String stringValue(String key, String fallback) {
        try {
            List<String> values = jdbc.query(
                    "SELECT setting_value FROM t_nm_setting WHERE setting_key = :key",
                    new MapSqlParameterSource("key", key),
                    (rs, rowNum) -> rs.getString(1));
            if (values.isEmpty()) {
                return fallback;
            }
            String value = values.get(0);
            return value == null ? fallback : value;
        } catch (Exception exception) {
            return fallback;
        }
    }

    public void put(String key, String value) {
        try {
            jdbc.update("INSERT INTO t_nm_setting (setting_key, setting_value, update_time) "
                            + "VALUES (:key, :value, UTC_TIMESTAMP(3)) "
                            + "ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), "
                            + "update_time = UTC_TIMESTAMP(3)",
                    new MapSqlParameterSource().addValue("key", key).addValue("value", value));
        } catch (DataAccessException exception) {
            throw ApiException.unavailable("设置数据库当前不可用");
        }
    }

    private static final class LinkedHashMapBuilder {
        private final Map<String, String> values = new java.util.LinkedHashMap<>();

        LinkedHashMapBuilder put(String key, Integer value, int min, int max) {
            if (value != null) {
                values.put(key, String.valueOf(Math.max(min, Math.min(max, value))));
            }
            return this;
        }

        LinkedHashMapBuilder put(String key, Long value, long min, long max) {
            if (value != null) {
                values.put(key, String.valueOf(Math.max(min, Math.min(max, value))));
            }
            return this;
        }

        Map<String, String> build() {
            return new HashMap<>(values);
        }
    }
}
