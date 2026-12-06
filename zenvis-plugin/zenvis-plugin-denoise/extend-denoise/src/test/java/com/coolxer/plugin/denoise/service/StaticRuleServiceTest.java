package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.model.EngineModels.RuleRecord;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StaticRuleServiceTest {

    private static final String MATCH_ALL =
            "{\"logic\":\"AND\",\"conditions\":[{\"field\":\"event_uid\",\"op\":\"exists\",\"value\":true}]}";

    private static final String INTERNAL_WHITELIST =
            "{\"logic\":\"AND\",\"conditions\":["
                    + "{\"field\":\"src_ip\",\"op\":\"cidr\",\"value\":"
                    + "[\"10.0.0.0/8\",\"172.16.0.0/12\",\"192.168.0.0/16\"]},"
                    + "{\"field\":\"severity\",\"op\":\"in\",\"value\":[\"LOW\",\"INFO\"]},"
                    + "{\"field\":\"outcome\",\"op\":\"equal\",\"value\":\"success\","
                    + "\"ignore_case\":true}]}";

    private static final String LOOPBACK_WHITELIST =
            "{\"logic\":\"AND\",\"conditions\":["
                    + "{\"field\":\"src_ip\",\"op\":\"cidr\",\"value\":\"127.0.0.0/8\"},"
                    + "{\"field\":\"severity\",\"op\":\"in\",\"value\":[\"LOW\",\"INFO\"]}]}";

    private final FingerprintService fingerprintService = new FingerprintService();
    private final StaticRuleService service = new StaticRuleService(new ConditionEvaluator());

    @Test
    void whitelistRuleBeatsUpstreamHandledState() {
        RawEvent event = event();
        event.handlingStatus = "HANDLED";

        StaticRuleService.StaticOutcome outcome = service.evaluate(
                event, fingerprintService.fingerprint(event),
                List.of(rule(2, "WHITELIST_CUSTOM", MATCH_ALL)));

        assertEquals("SUPPRESSED", outcome.decision());
        assertEquals("WHITELIST", outcome.staticDecision());
        assertEquals(2L, outcome.staticRuleId());
    }

    @Test
    void fingerprintRuleMatchesEquivalentEvent() {
        RawEvent first = event();
        RawEvent second = event();
        second.eventUid = "evt-00000002";
        second.receivedAt = "2026-11-25T10:00:09Z";
        String fingerprint = fingerprintService.fingerprint(first);

        StaticRuleService.StaticOutcome outcome = service.evaluate(
                second, fingerprintService.fingerprint(second),
                List.of(rule(3, "WHITELIST_FINGERPRINT", identity(
                        "fingerprint", fingerprint))));

        assertEquals("SUPPRESSED", outcome.decision());
        assertEquals("WHITELIST", outcome.staticDecision());
        assertEquals(3L, outcome.staticRuleId());
    }

    @Test
    void eventUidRuleMatchesCurrentEvent() {
        RawEvent event = event();
        StaticRuleService.StaticOutcome outcome = service.evaluate(
                event, fingerprintService.fingerprint(event),
                List.of(rule(4, "WHITELIST_EVENT_UID", identity(
                        "event_uid", event.eventUid))));

        assertEquals("SUPPRESSED", outcome.decision());
        assertEquals("WHITELIST", outcome.staticDecision());
        assertEquals(4L, outcome.staticRuleId());
    }

    @Test
    void upstreamHandledStatusIsFallbackWhenNoWhitelistMatches() {
        RawEvent event = event();
        event.handlingStatus = "FALSE_POSITIVE";
        StaticRuleService.StaticOutcome outcome = service.evaluate(
                event, fingerprintService.fingerprint(event),
                List.of(rule(2, "WHITELIST_CUSTOM",
                        "{\"field\":\"severity\",\"op\":\"equal\",\"value\":\"LOW\"}")));

        assertEquals("SUPPRESSED", outcome.decision());
        assertEquals("UPSTREAM_HANDLED", outcome.staticDecision());
        assertNull(outcome.staticRuleId());
        assertTrue(outcome.suppressReason().contains("FALSE_POSITIVE"));
    }

    @Test
    void unmatchedEventIsKept() {
        RawEvent event = event();
        StaticRuleService.StaticOutcome outcome = service.evaluate(
                event, fingerprintService.fingerprint(event),
                List.of(rule(3, "WHITELIST_CUSTOM",
                        "{\"field\":\"severity\",\"op\":\"equal\",\"value\":\"LOW\"}")));

        assertEquals("KEPT", outcome.decision());
        assertEquals("NONE", outcome.staticDecision());
        assertNull(outcome.suppressReason());
    }

    @Test
    void unknownRuleTypeIsIgnored() {
        RawEvent event = event();
        StaticRuleService.StaticOutcome outcome = service.evaluate(
                event, fingerprintService.fingerprint(event),
                List.of(rule(1, "UNKNOWN", MATCH_ALL)));

        assertEquals("KEPT", outcome.decision());
        assertEquals("NONE", outcome.staticDecision());
    }

    @Test
    void internalWhitelistSuppressesPrivateLowRiskSuccessfulEvent() {
        RawEvent event = event();
        event.srcIp = "10.1.2.3";
        event.severity = "LOW";
        event.outcome = "SUCCESS";

        StaticRuleService.StaticOutcome outcome = service.evaluate(
                event, fingerprintService.fingerprint(event),
                List.of(rule(7, "WHITELIST_CUSTOM", INTERNAL_WHITELIST),
                        rule(8, "WHITELIST_CUSTOM", LOOPBACK_WHITELIST)));

        assertEquals("SUPPRESSED", outcome.decision());
        assertEquals("WHITELIST", outcome.staticDecision());
        assertEquals(7L, outcome.staticRuleId());
    }

    @Test
    void internalWhitelistKeepsPublicSourceOrHighSeverity() {
        RawEvent publicSource = event();
        publicSource.srcIp = "203.0.113.10";
        publicSource.severity = "LOW";
        publicSource.outcome = "success";
        RawEvent highSeverity = event();
        highSeverity.srcIp = "10.1.2.3";
        highSeverity.severity = "HIGH";
        highSeverity.outcome = "success";

        List<RuleRecord> rules = List.of(
                rule(7, "WHITELIST_CUSTOM", INTERNAL_WHITELIST),
                rule(8, "WHITELIST_CUSTOM", LOOPBACK_WHITELIST));

        assertEquals("KEPT", service.evaluate(publicSource,
                fingerprintService.fingerprint(publicSource), rules).decision());
        assertEquals("KEPT", service.evaluate(highSeverity,
                fingerprintService.fingerprint(highSeverity), rules).decision());
    }

    @Test
    void loopbackWhitelistSuppressesLowRiskEvent() {
        RawEvent event = event();
        event.srcIp = "127.0.0.1";
        event.severity = "INFO";

        StaticRuleService.StaticOutcome outcome = service.evaluate(
                event, fingerprintService.fingerprint(event),
                List.of(rule(7, "WHITELIST_CUSTOM", INTERNAL_WHITELIST),
                        rule(8, "WHITELIST_CUSTOM", LOOPBACK_WHITELIST)));

        assertEquals("SUPPRESSED", outcome.decision());
        assertEquals("WHITELIST", outcome.staticDecision());
        assertEquals(8L, outcome.staticRuleId());
    }

    private String identity(String field, String value) {
        return "{\"logic\":\"AND\",\"conditions\":[{\"field\":\"" + field
                + "\",\"op\":\"in\",\"value\":[\"" + value + "\"]}]}";
    }

    private RuleRecord rule(long id, String type, String conditions) {
        RuleRecord rule = new RuleRecord();
        rule.id = id;
        rule.stage = "STATIC";
        rule.ruleType = type;
        rule.name = type + "-" + id;
        rule.conditions = conditions;
        rule.priority = (int) id;
        rule.enabled = true;
        rule.permanent = true;
        return rule;
    }

    private RawEvent event() {
        RawEvent event = new RawEvent();
        event.eventUid = "evt-00000001";
        event.sourceId = "waf-01";
        event.eventTime = "2026-11-25T10:00:00Z";
        event.receivedAt = "2026-11-25T10:00:02Z";
        event.severity = "HIGH";
        event.attackStage = "INITIAL_ACCESS";
        event.srcIp = "203.0.113.10";
        event.dstIp = "10.24.8.15";
        event.dstPort = 443;
        event.userName = "alice";
        event.hostName = "web-01";
        event.assetId = "asset-001";
        event.assetCriticality = "HIGH";
        event.handlingStatus = "OPEN";
        event.message = "SQL injection detected";
        event.rawPayload = "raw";
        event.labels = "{}";
        event.ext = "{}";
        return event;
    }
}
