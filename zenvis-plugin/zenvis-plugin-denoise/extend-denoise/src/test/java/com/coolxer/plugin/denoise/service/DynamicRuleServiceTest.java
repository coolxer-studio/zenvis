package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.model.EngineModels.RuleRecord;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DynamicRuleServiceTest {

    private static final String MATCH_ALL =
            "{\"logic\":\"AND\",\"conditions\":[{\"field\":\"event_uid\",\"op\":\"exists\",\"value\":true}]}";

    private final FingerprintService fingerprintService = new FingerprintService();
    private final DynamicRuleService service =
            new DynamicRuleService(new ConditionEvaluator(), fingerprintService, 120);

    @Test
    void exactDuplicateUsesStableClusterId() {
        RuleRecord rule = dynamicRule(10, "EXACT_DUPLICATE", 300, null);
        RawEvent first = event("evt-00000001");
        RawEvent second = event("evt-00000002");

        DynamicRuleService.DynamicOutcome firstOutcome = service.evaluate(
                first, fingerprintService.fingerprint(first), List.of(rule));
        DynamicRuleService.DynamicOutcome secondOutcome = service.evaluate(
                second, fingerprintService.fingerprint(second), List.of(rule));

        assertEquals("EXACT_DUPLICATE", firstOutcome.ruleType());
        assertEquals(firstOutcome.clusterId(), secondOutcome.clusterId());
        assertEquals(firstOutcome.clusterId(), firstOutcome.resultId());
    }

    @Test
    void timeWindowGroupUsesWindowStartAndGroupKey() {
        RuleRecord rule = dynamicRule(11, "TIME_WINDOW_GROUP", 300, "dst_ip");
        RawEvent first = event("evt-00000001");
        first.eventTime = "2026-11-25T10:00:10Z";
        RawEvent second = event("evt-00000002");
        second.eventTime = "2026-11-25T10:04:59Z";
        RawEvent nextWindow = event("evt-00000003");
        nextWindow.eventTime = "2026-11-25T10:05:00Z";

        DynamicRuleService.DynamicOutcome firstOutcome = service.evaluate(
                first, fingerprintService.fingerprint(first), List.of(rule));
        DynamicRuleService.DynamicOutcome secondOutcome = service.evaluate(
                second, fingerprintService.fingerprint(second), List.of(rule));
        DynamicRuleService.DynamicOutcome nextOutcome = service.evaluate(
                nextWindow, fingerprintService.fingerprint(nextWindow), List.of(rule));

        assertEquals(firstOutcome.clusterId(), secondOutcome.clusterId());
        assertNotEquals(firstOutcome.clusterId(), nextOutcome.clusterId());
    }

    @Test
    void differentGroupValueProducesDifferentCluster() {
        RuleRecord rule = dynamicRule(11, "TIME_WINDOW_GROUP", 300, "dst_ip");
        RawEvent first = event("evt-00000001");
        RawEvent second = event("evt-00000002");
        second.dstIp = "10.24.8.99";

        DynamicRuleService.DynamicOutcome firstOutcome = service.evaluate(
                first, fingerprintService.fingerprint(first), List.of(rule));
        DynamicRuleService.DynamicOutcome secondOutcome = service.evaluate(
                second, fingerprintService.fingerprint(second), List.of(rule));

        assertNotEquals(firstOutcome.clusterId(), secondOutcome.clusterId());
    }

    @Test
    void marksLateEventsAfterWindowAndTolerance() {
        RuleRecord rule = dynamicRule(12, "TIME_WINDOW_GROUP", 300, "dst_ip");
        RawEvent onTime = event("evt-00000001");
        onTime.eventTime = "2026-11-25T10:00:05Z";
        onTime.receivedAt = "2026-11-25T10:06:00Z";
        RawEvent late = event("evt-00000002");
        late.eventTime = "2026-11-25T10:00:05Z";
        late.receivedAt = "2026-11-25T10:08:00Z";

        assertFalse(service.evaluate(onTime, fingerprintService.fingerprint(onTime),
                List.of(rule)).lateEvent());
        assertTrue(service.evaluate(late, fingerprintService.fingerprint(late),
                List.of(rule)).lateEvent());
    }

    @Test
    void firstMatchingRuleWins() {
        RuleRecord highPriority = dynamicRule(20, "EXACT_DUPLICATE", 300, null);
        RuleRecord lowPriority = dynamicRule(21, "TIME_WINDOW_GROUP", 300, "dst_ip");
        RuleRecord second = dynamicRule(22, "EXACT_DUPLICATE", 300, null);
        RawEvent event = event("evt-00000001");

        DynamicRuleService.DynamicOutcome outcome = service.evaluate(
                event, fingerprintService.fingerprint(event), List.of(second, highPriority, lowPriority));

        assertEquals(22L, outcome.ruleId());
        assertEquals("EXACT_DUPLICATE", outcome.ruleType());
    }

    @Test
    void unmatchedEventBecomesSingletonResult() {
        RuleRecord rule = dynamicRule(30, "EXACT_DUPLICATE", 300, null);
        rule.conditions = "{\"field\":\"severity\",\"op\":\"equal\",\"value\":\"CRITICAL\"}";
        RawEvent event = event("evt-00000001");

        DynamicRuleService.DynamicOutcome outcome = service.evaluate(
                event, fingerprintService.fingerprint(event), List.of(rule));

        assertNull(outcome.ruleId());
        assertEquals("EVENT", outcome.ruleType());
        assertNull(outcome.clusterId());
        assertEquals(fingerprintService.resultIdForEvent(event.eventUid), outcome.resultId());
    }

    private RuleRecord dynamicRule(long id, String type, int windowSeconds, String groupBy) {
        RuleRecord rule = new RuleRecord();
        rule.id = id;
        rule.stage = "DYNAMIC";
        rule.ruleType = type;
        rule.name = type + "-" + id;
        rule.conditions = MATCH_ALL;
        rule.priority = (int) id;
        rule.windowSeconds = windowSeconds;
        rule.groupBy = groupBy;
        rule.enabled = true;
        return rule;
    }

    private RawEvent event(String uid) {
        RawEvent event = new RawEvent();
        event.eventUid = uid;
        event.sourceId = "waf-01";
        event.sourceName = "边界 WAF";
        event.product = "WAF";
        event.vendor = "Example";
        event.logType = "waf";
        event.eventId = "1001";
        event.eventTime = "2026-11-25T10:00:10Z";
        event.receivedAt = "2026-11-25T10:00:12Z";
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
        event.labels = "{}";
        event.ext = "{}";
        return event;
    }
}
