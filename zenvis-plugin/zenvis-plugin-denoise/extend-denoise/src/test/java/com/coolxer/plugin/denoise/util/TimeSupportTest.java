package com.coolxer.plugin.denoise.util;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class TimeSupportTest {

    @Test
    void parsesNaiveUtcTimeWithTrimmedFractionDigits() {
        assertEquals(Instant.parse("2026-11-25T15:56:23.290Z"),
                TimeSupport.parse("2026-11-25 15:56:23.29"));
        assertEquals(Instant.parse("2026-11-25T15:56:23.200Z"),
                TimeSupport.parse("2026-11-25 15:56:23.2"));
        assertEquals(Instant.parse("2026-11-25T15:56:23Z"),
                TimeSupport.parse("2026-11-25 15:56:23"));
    }

    @Test
    void formatsClickHouseTimeAsShanghaiWallTime() {
        assertEquals("2026-11-25 20:00:00.000",
                TimeSupport.clickhouseTime(Instant.parse("2026-11-25T12:00:00Z")));
    }

    @Test
    void parsesClickHouseLocalTimeAsShanghaiInstant() {
        assertEquals(Instant.parse("2026-11-25T12:00:00Z"),
                TimeSupport.parseClickhouse("2026-11-25 20:00:00"));
        assertEquals(Instant.parse("2026-11-25T12:00:00Z"),
                TimeSupport.parseClickhouse("2026-11-25 20:00:00.000"));
        assertEquals("2026-11-25T12:00:00Z",
                TimeSupport.rfc3339FromClickhouse("2026-11-25 20:00:00.000"));
    }

    @Test
    void clickHouseParserHonorsExplicitOffset() {
        assertEquals(Instant.parse("2026-11-25T12:00:00Z"),
                TimeSupport.parseClickhouse("2026-11-25T20:00:00+08:00"));
    }

    @Test
    void mysqlTimeKeepsThreeFractionDigitsForTrimmedClickHouseValue() {
        assertNotNull(TimeSupport.mysqlUtc("2026-11-25T15:56:23.29Z"));
        assertEquals("2026-11-25 15:56:23.290",
                TimeSupport.mysqlUtc("2026-11-25T15:56:23.29Z"));
    }

    @Test
    void clickHouseCursorRoundTripsIntoUtcWatermark() {
        String cursor = TimeSupport.rfc3339FromClickhouse("2026-11-25 20:00:00.000");
        assertEquals("2026-11-25T12:00:00Z", cursor);
        assertEquals("2026-11-25 12:00:00.000", TimeSupport.mysqlUtc(cursor));
        assertEquals("2026-11-25 20:00:00.000", TimeSupport.clickhouseTime(cursor));
    }
}
