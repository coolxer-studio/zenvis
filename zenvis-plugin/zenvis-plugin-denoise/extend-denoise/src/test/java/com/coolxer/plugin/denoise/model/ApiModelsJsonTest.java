package com.coolxer.plugin.denoise.model;

import com.coolxer.plugin.denoise.api.PageData;
import com.coolxer.plugin.denoise.api.ResponseWrap;
import com.coolxer.plugin.denoise.model.ApiModels.AuthStatus;
import com.coolxer.plugin.denoise.model.ApiModels.OverviewStats;
import com.coolxer.plugin.denoise.model.ApiModels.RuleUpsert;
import com.coolxer.plugin.denoise.model.ApiModels.RuleView;
import com.coolxer.plugin.denoise.model.ApiModels.RunDetail;
import com.coolxer.plugin.denoise.model.ApiModels.RunView;
import com.coolxer.plugin.denoise.model.ApiModels.ScheduleUpsert;
import com.coolxer.plugin.denoise.model.ApiModels.ScheduleView;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiModelsJsonTest {

    private final ObjectMapper mapper = JsonSupport.mapper();

    @Test
    void pageDataAndRunViewSerializeAsSnakeCase() throws Exception {
        RunView run = new RunView("run-1", "AUTO", "SUCCEEDED", "2026-11-25T10:00:00Z",
                "2026-11-25T10:01:00Z", "2026-11-24T10:00:00Z",
                "2026-11-25T10:00:00Z", "2026-11-25T10:00:00Z",
                100, 30, 70, 5, 20, null, "system");
        PageData<RunView> page = new PageData<>(List.of(run), 1, 2, 20);

        String json = mapper.writeValueAsString(page);

        assertTrue(json.contains("\"items\""));
        assertTrue(json.contains("\"per_page\":20"));
        assertTrue(json.contains("\"run_id\":\"run-1\""));
        assertTrue(json.contains("\"range_from\":\"2026-11-24T10:00:00Z\""));
        assertTrue(json.contains("\"scheduled_for\":\"2026-11-25T10:00:00Z\""));
        assertTrue(json.contains("\"scanned_events\":100"));
        assertTrue(json.contains("\"merged_clusters\":5"));
        assertTrue(json.contains("\"error_message\""));
    }

    @Test
    void runDetailSerializesRangeAndDuration() throws Exception {
        RunDetail detail = new RunDetail("run-1", "MANUAL", "FAILED",
                "2026-11-25T10:00:00Z", "2026-11-25T10:02:00Z", 120L,
                100, 30, 70, 5, 20, "worker failed", "system",
                "2026-11-24T00:00:00Z", "2026-11-24T06:00:00Z",
                "2026-11-25T00:00:00Z",
                "2026-11-25T10:00:00Z");

        String json = mapper.writeValueAsString(detail);

        assertTrue(json.contains("\"duration_seconds\":120"));
        assertTrue(json.contains("\"range_from\":\"2026-11-24T00:00:00Z\""));
        assertTrue(json.contains("\"scheduled_for\":\"2026-11-25T00:00:00Z\""));
        assertFalse(json.contains("watermark"));
        assertTrue(json.contains("\"created_at\":\"2026-11-25T10:00:00Z\""));
    }

    @Test
    void requestRecordsDeserializeSnakeCase() throws Exception {
        RuleUpsert request = mapper.readValue(
                "{\"stage\":\"DYNAMIC\",\"rule_type\":\"TIME_WINDOW_GROUP\",\"name\":\"group\","
                        + "\"window_seconds\":600,\"group_by\":\"dst_ip,src_ip\",\"priority\":20,"
                        + "\"enabled\":true,\"ttl_seconds\":3600,\"permanent\":false,"
                        + "\"source_id\":\"waf-01\"}",
                RuleUpsert.class);

        assertEquals("DYNAMIC", request.stage());
        assertEquals("TIME_WINDOW_GROUP", request.ruleType());
        assertEquals(600, request.windowSeconds());
        assertEquals("dst_ip,src_ip", request.groupBy());
        assertEquals(20, request.priority());
        assertTrue(request.enabled());
        assertEquals(3600, request.ttlSeconds());
        assertFalse(request.permanent());
        assertEquals("waf-01", request.sourceId());
    }

    @Test
    void scheduleModelsUseSnakeCase() throws Exception {
        ScheduleUpsert request = mapper.readValue(
                "{\"enabled\":true,\"cron_expression\":\"10 0 * * *\","
                        + "\"start_offset_days\":1,\"start_offset_hours\":0,"
                        + "\"end_offset_days\":0,\"end_offset_hours\":0}",
                ScheduleUpsert.class);
        assertEquals("10 0 * * *", request.cronExpression());
        assertEquals(1, request.startOffsetDays());

        ScheduleView view = new ScheduleView(true, "10 0 * * *", "Asia/Shanghai",
                1, 0, 0, 0, "2026-11-29T16:10:00Z",
                "2026-11-28T16:10:00Z", "2026-11-29T16:10:00Z",
                "2026-11-27T16:10:00Z", "2026-11-28T16:10:00Z",
                "2026-11-28T16:10:00Z", "run-1", "SUCCEEDED",
                "2026-11-29T10:00:00Z");
        String json = mapper.writeValueAsString(view);
        assertTrue(json.contains("\"cron_expression\":\"10 0 * * *\""));
        assertTrue(json.contains("\"start_offset_days\":1"));
        assertTrue(json.contains("\"suggested_manual_from\""));
        assertTrue(json.contains("\"latest_run_status\":\"SUCCEEDED\""));
    }

    @Test
    void ruleViewSerializesLifecycleFields() throws Exception {
        RuleView view = new RuleView(11, "STATIC", "WHITELIST_FINGERPRINT", "指纹", "",
                "{\"logic\":\"AND\",\"conditions\":[]}", Map.of("values", List.of("abc")),
                0, null, null, true, false, "2026-11-30T00:00:00Z", null,
                "ACTIVE", "2026-11-29T00:00:00Z", "2026-11-29T00:00:00Z");

        String json = mapper.writeValueAsString(view);

        assertTrue(json.contains("\"rule_type\":\"WHITELIST_FINGERPRINT\""));
        assertTrue(json.contains("\"expires_at\":\"2026-11-30T00:00:00Z\""));
        assertTrue(json.contains("\"revoked_at\":null"));
        assertTrue(json.contains("\"status\":\"ACTIVE\""));
    }

    @Test
    void authStatusDoesNotExposeAdminConfiguration() throws Exception {
        String json = mapper.writeValueAsString(new AuthStatus(true, "PAGE"));

        assertTrue(json.contains("\"can_write\":true"));
        assertTrue(json.contains("\"auth_mode\":\"PAGE\""));
        assertFalse(json.contains("admin_configured"));
    }

    @Test
    void overviewStatsSerializesEventAndIngestCounts() throws Exception {
        OverviewStats stats = new OverviewStats(120L, 400L, 20L, 100L, 30L, 12L,
                4L, 2L, 0.1667, "RUNNING", "2026-11-25T10:00:00Z");

        String json = mapper.writeValueAsString(stats);

        assertTrue(json.contains("\"raw_events\":120"));
        assertTrue(json.contains("\"received_events\":400"));
        assertTrue(json.contains("\"suppressed_events\":20"));
        assertTrue(json.contains("\"suppress_rate\":0.1667"));
        assertTrue(json.contains("\"last_run_status\":\"RUNNING\""));
    }

    @Test
    void responseWrapUsesZeroForSuccess() {
        ResponseWrap<String> response = ResponseWrap.success("ok");
        assertEquals(0, response.getStatus());
        assertEquals("ok", response.getData());
        ResponseWrap<?> failure = ResponseWrap.fail(403, "forbidden");
        assertEquals(403, failure.getStatus());
        assertEquals("forbidden", failure.getMsg());
    }
}
