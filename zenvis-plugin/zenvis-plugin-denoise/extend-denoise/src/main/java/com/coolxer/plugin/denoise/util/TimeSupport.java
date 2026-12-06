package com.coolxer.plugin.denoise.util;

import com.coolxer.plugin.denoise.api.ApiException;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;

public final class TimeSupport {

    private static final DateTimeFormatter CH_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final ZoneId CLICKHOUSE_ZONE = ZoneId.of("Asia/Shanghai");
    /**
     * ClickHouse 的 DateTime64 文本会去掉小数末尾的 0（例如 {@code 15:56:23.29}），
     * 因此解析必须接受 0–9 位小数，不能只接受固定 3 位。
     */
    private static final DateTimeFormatter CH_TIME_PARSE = new DateTimeFormatterBuilder()
            .appendPattern("yyyy-MM-dd HH:mm:ss")
            .optionalStart()
            .appendFraction(ChronoField.NANO_OF_SECOND, 1, 9, true)
            .optionalEnd()
            .toFormatter();

    private TimeSupport() {
    }

    public static Instant parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.parse(text, CH_TIME_PARSE).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    public static Instant requireInstant(String value, String field) {
        Instant instant = parse(value);
        if (instant == null) {
            throw ApiException.badRequest(field + " 必须是 RFC3339 或 UTC 时间");
        }
        return instant;
    }

    public static String rfc3339(Instant instant) {
        return instant == null ? null : DateTimeFormatter.ISO_INSTANT.format(instant);
    }

    public static String rfc3339(String raw) {
        Instant instant = parse(raw);
        return instant == null ? raw : rfc3339(instant);
    }

    /**
     * ClickHouse 的 DateTime64 列按 Asia/Shanghai 解析和输出，因此写入查询参数时必须
     * 使用本地墙上时间，不能使用 UTC 墙上时间。
     */
    public static String clickhouseTime(Instant instant) {
        return instant == null ? null : CH_TIME.format(LocalDateTime.ofInstant(instant, CLICKHOUSE_ZONE));
    }

    public static String clickhouseTime(String raw) {
        Instant instant = parseClickhouse(raw);
        return instant == null ? raw : clickhouseTime(instant);
    }

    /**
     * 解析 ClickHouse DateTime64 返回的 Asia/Shanghai 墙上时间；带时区的值仍按显式时区解析。
     */
    public static Instant parseClickhouse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.parse(text, CH_TIME_PARSE).atZone(CLICKHOUSE_ZONE).toInstant();
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.parse(text).atZone(CLICKHOUSE_ZONE).toInstant();
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    public static String mysqlTime(LocalDateTime value) {
        return value == null ? null : DateTimeFormatter.ISO_INSTANT.format(value.toInstant(ZoneOffset.UTC));
    }

    /**
     * MySQL DATETIME 列统一保存 UTC 墙上时间。使用字符串绑定，避免 JDBC 驱动按
     * connectionTimeZone 转换 Timestamp，导致与 UTC_TIMESTAMP(3) 比较时出现时区偏移。
     */
    public static String mysqlUtc(Instant instant) {
        return instant == null ? null : CH_TIME.format(LocalDateTime.ofInstant(instant, ZoneOffset.UTC));
    }

    public static String mysqlUtc(String raw) {
        return mysqlUtc(parse(raw));
    }

    public static String rfc3339FromMysql(String value) {
        Instant instant = parse(value);
        return instant == null ? value : rfc3339(instant);
    }

    public static String rfc3339FromClickhouse(String value) {
        Instant instant = parseClickhouse(value);
        return instant == null ? value : rfc3339(instant);
    }

    public static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    public static Timestamp timestamp(String value) {
        Instant instant = parse(value);
        return timestamp(instant);
    }

    public static long epochSecond(Instant instant) {
        return instant.getEpochSecond();
    }

    public static Instant floor(Instant instant, int seconds) {
        long epoch = instant.getEpochSecond();
        long size = Math.max(1, seconds);
        return Instant.ofEpochSecond(Math.floorDiv(epoch, size) * size);
    }

    public static boolean isAfter(Instant left, Instant right) {
        return left != null && right != null && left.isAfter(right);
    }

    public static boolean exceeds(Instant from, Instant to, Duration max) {
        return from != null && to != null && Duration.between(from, to).compareTo(max) > 0;
    }
}
