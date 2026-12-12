package com.coolxer.service.config;

import org.springframework.util.StringUtils;

/**
 * Resolves the effective ClickHouse table identity used by Meta conflict checks.
 */
public final class MetaTableNames {

    private MetaTableNames() {
    }

    public static String effective(String tableName) {
        String trimmed = tableName == null ? "" : tableName.trim();
        if (!StringUtils.hasText(trimmed)) {
            return "";
        }
        return trimmed.contains(".") ? trimmed : "zenvis." + trimmed;
    }
}
