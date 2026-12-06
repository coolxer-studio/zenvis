package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.util.Hashing;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class FingerprintServiceTest {

    private final FingerprintService service = new FingerprintService();

    @Test
    void fingerprintExcludesEventUidAndReceivedAt() {
        RawEvent first = event();
        RawEvent second = event();
        second.eventUid = "evt-99999999";
        second.receivedAt = "2026-11-25T11:00:00Z";
        assertEquals(service.fingerprint(first), service.fingerprint(second));
    }

    @Test
    void fingerprintChangesWithContent() {
        RawEvent first = event();
        RawEvent second = event();
        second.message = "different message";
        assertNotEquals(service.fingerprint(first), service.fingerprint(second));
    }

    @Test
    void fingerprintNormalizesJsonObjectKeyOrder() {
        RawEvent first = event();
        first.labels = "{\"env\":\"prod\",\"team\":\"soc\"}";
        RawEvent second = event();
        second.labels = "{\"team\":\"soc\",\"env\":\"prod\"}";
        assertEquals(service.fingerprint(first), service.fingerprint(second));
    }

    @Test
    void fingerprintIsStableForEquivalentTimestamps() {
        RawEvent first = event();
        first.eventTime = "2026-11-25T10:00:00Z";
        RawEvent second = event();
        second.eventTime = "2026-11-25T10:00:00.000Z";
        assertEquals(service.fingerprint(first), service.fingerprint(second));
    }

    @Test
    void resultAndClusterIdsAreDeterministic() {
        assertEquals(Hashing.sha256("EVENT|evt-00000001"),
                service.resultIdForEvent("evt-00000001"));
        assertEquals(
                service.clusterId("TIME_WINDOW_GROUP", 12, Instant.parse("2026-11-25T10:00:00Z"), "dst=1.2.3.4"),
                service.clusterId("TIME_WINDOW_GROUP", 12, Instant.parse("2026-11-25T10:00:00Z"), "dst=1.2.3.4"));
    }

    @Test
    void groupKeyUsesOnlySelectedWhitelistedFields() {
        RawEvent first = event();
        RawEvent second = event();
        second.eventUid = "evt-00000002";
        second.srcIp = "198.51.100.9";
        second.eventTime = "2026-11-25T10:03:00Z";
        assertEquals(service.groupKey("dst_ip", first), service.groupKey("dst_ip", second));
        assertNotEquals(service.groupKey("dst_ip,src_ip", first), service.groupKey("dst_ip,src_ip", second));
    }

    private RawEvent event() {
        RawEvent event = new RawEvent();
        event.eventUid = "evt-00000001";
        event.sourceId = "waf-01";
        event.sourceName = "边界 WAF";
        event.product = "WAF";
        event.vendor = "Example";
        event.logType = "waf";
        event.eventId = "1001";
        event.eventTime = "2026-11-25T10:00:00Z";
        event.receivedAt = "2026-11-25T10:00:02Z";
        event.severity = "HIGH";
        event.category = "intrusion";
        event.ruleId = "1001";
        event.attackStage = "INITIAL_ACCESS";
        event.srcIp = "203.0.113.10";
        event.srcPort = 45123;
        event.dstIp = "10.24.8.15";
        event.dstPort = 443;
        event.userName = "alice";
        event.hostName = "web-01";
        event.assetId = "asset-001";
        event.assetCriticality = "HIGH";
        event.action = "block";
        event.outcome = "blocked";
        event.handlingStatus = "OPEN";
        event.confidence = 0.92;
        event.message = "SQL injection detected";
        event.rawPayload = "raw";
        event.labels = "{\"env\":\"prod\"}";
        event.ext = "{}";
        return event;
    }
}
