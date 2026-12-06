package com.coolxer.plugin.denoise.repository;

import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClickHouseDenoiseRepositoryTest {

    @Test
    void eventJsonRebuildsStandardFieldsAndUtcTimes() {
        RawEvent event = fullEvent();

        JsonNode json = JsonSupport.readTree(ClickHouseDenoiseRepository.eventJson(event));

        assertEquals("evt-00000001", json.path("event_uid").asText());
        assertEquals("1.0", json.path("schema_version").asText());
        assertEquals("waf-01", json.path("source_id").asText());
        assertEquals("边界 WAF", json.path("source_name").asText());
        assertEquals("WAF", json.path("product").asText());
        assertEquals("Example", json.path("vendor").asText());
        assertEquals("waf", json.path("log_type").asText());
        assertEquals("1001", json.path("event_id").asText());
        assertEquals("2026-11-25T10:00:10Z", json.path("event_time").asText());
        assertEquals("2026-11-25T10:00:12Z", json.path("received_at").asText());
        assertEquals("CRITICAL", json.path("severity").asText());
        assertEquals("intrusion", json.path("category").asText());
        assertEquals("1001", json.path("rule_id").asText());
        assertEquals("SQL 注入", json.path("rule_name").asText());
        assertEquals("IMPACT", json.path("attack_stage").asText());
        assertEquals("203.0.113.10", json.path("src_ip").asText());
        assertEquals(45123, json.path("src_port").asInt());
        assertEquals("10.24.8.15", json.path("dst_ip").asText());
        assertEquals(443, json.path("dst_port").asInt());
        assertEquals("alice", json.path("user_name").asText());
        assertEquals("web-01", json.path("host_name").asText());
        assertEquals("asset-001", json.path("asset_id").asText());
        assertEquals("CRITICAL", json.path("asset_criticality").asText());
        assertEquals("block", json.path("action").asText());
        assertEquals("blocked", json.path("outcome").asText());
        assertEquals("OPEN", json.path("handling_status").asText());
        assertEquals(1.0, json.path("confidence").asDouble(), 0.0001);
        assertEquals("SQL injection detected", json.path("message").asText());
        assertEquals("raw", json.path("raw_payload").asText());
        assertTrue(json.path("labels").isObject());
        assertEquals("prod", json.path("labels").path("env").asText());
        assertTrue(json.path("ext").isArray());
        assertEquals(2, json.path("ext").size());
    }

    @Test
    void eventJsonKeepsRawPayloadAsTextAndPreservesUnknownJsonText() {
        RawEvent event = fullEvent();
        event.rawPayload = "{\"vendor\":\"raw\"}";
        event.labels = "not-json";

        JsonNode json = JsonSupport.readTree(ClickHouseDenoiseRepository.eventJson(event));

        assertTrue(json.path("raw_payload").isTextual());
        assertEquals("{\"vendor\":\"raw\"}", json.path("raw_payload").asText());
        assertTrue(json.path("labels").isTextual());
        assertEquals("not-json", json.path("labels").asText());
    }

    @Test
    void eventJsonUsesNullForEmptyNullableAndJsonValues() {
        RawEvent event = fullEvent();
        event.srcPort = null;
        event.dstPort = null;
        event.confidence = null;
        event.labels = null;
        event.ext = " ";

        JsonNode json = JsonSupport.readTree(ClickHouseDenoiseRepository.eventJson(event));

        assertTrue(json.path("src_port").isNull());
        assertTrue(json.path("dst_port").isNull());
        assertTrue(json.path("confidence").isNull());
        assertTrue(json.path("labels").isNull());
        assertTrue(json.path("ext").isNull());
    }

    private RawEvent fullEvent() {
        RawEvent event = new RawEvent();
        event.eventUid = "evt-00000001";
        event.schemaVersion = "1.0";
        event.sourceId = "waf-01";
        event.sourceName = "边界 WAF";
        event.product = "WAF";
        event.vendor = "Example";
        event.logType = "waf";
        event.eventId = "1001";
        event.eventTime = "2026-11-25T10:00:10Z";
        event.receivedAt = "2026-11-25T10:00:12Z";
        event.severity = "CRITICAL";
        event.category = "intrusion";
        event.ruleId = "1001";
        event.ruleName = "SQL 注入";
        event.attackStage = "IMPACT";
        event.srcIp = "203.0.113.10";
        event.srcPort = 45123;
        event.dstIp = "10.24.8.15";
        event.dstPort = 443;
        event.userName = "alice";
        event.hostName = "web-01";
        event.assetId = "asset-001";
        event.assetCriticality = "CRITICAL";
        event.action = "block";
        event.outcome = "blocked";
        event.handlingStatus = "OPEN";
        event.confidence = 1.0;
        event.message = "SQL injection detected";
        event.rawPayload = "raw";
        event.labels = "{\"env\":\"prod\"}";
        event.ext = "[1,2]";
        return event;
    }
}
