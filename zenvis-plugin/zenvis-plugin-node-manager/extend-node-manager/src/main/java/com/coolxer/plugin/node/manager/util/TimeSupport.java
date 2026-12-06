package com.coolxer.plugin.node.manager.util;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;

public final class TimeSupport {

    private TimeSupport() {
    }

    public static Timestamp now() {
        return Timestamp.from(Instant.now());
    }

    public static Timestamp from(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    public static String iso(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant().toString();
    }

    public static String iso(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant().toString();
    }

    public static Instant parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (java.time.format.DateTimeParseException exception) {
            return OffsetDateTime.parse(value).toInstant();
        }
    }
}
