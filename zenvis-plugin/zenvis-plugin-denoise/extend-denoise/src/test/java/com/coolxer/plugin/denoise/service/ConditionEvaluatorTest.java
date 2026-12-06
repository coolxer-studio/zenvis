package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import org.junit.jupiter.api.Test;

import java.util.StringJoiner;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConditionEvaluatorTest {

    private final ConditionEvaluator evaluator = new ConditionEvaluator();

    @Test
    void matchesNestedAndOr() {
        String conditions = """
                {"logic":"AND","conditions":[
                  {"field":"severity","op":"equal","value":"HIGH"},
                  {"logic":"OR","conditions":[
                    {"field":"dst_port","op":"equal","value":443},
                    {"field":"dst_port","op":"equal","value":8443}
                  ]}
                ]}
                """;
        assertTrue(evaluator.match(conditions, event()));
    }

    @Test
    void supportsAllOperators() {
        assertTrue(match("severity", "equal", "\"HIGH\""));
        assertTrue(match("severity", "notequal", "\"LOW\""));
        assertTrue(match("severity", "in", "[\"HIGH\",\"CRITICAL\"]"));
        assertTrue(match("severity", "notin", "[\"LOW\",\"INFO\"]"));
        assertTrue(match("message", "contains", "\"injection\""));
        assertTrue(match("message", "prefix", "\"SQL\""));
        assertTrue(match("message", "suffix", "\"detected\""));
        assertTrue(match("message", "regex", "\"^SQL\\\\s+injection\""));
        assertTrue(match("src_ip", "cidr", "\"203.0.113.0/24\""));
        assertTrue(match("dst_port", "gt", "80"));
        assertTrue(match("dst_port", "gte", "443"));
        assertTrue(match("dst_port", "lt", "8443"));
        assertTrue(match("dst_port", "lte", "443"));
        assertTrue(match("user_name", "exists", "true"));
        assertTrue(match("category", "exists", "false"));
    }

    @Test
    void ignoreCaseOnlyWhenRequested() {
        assertFalse(match("severity", "equal", "\"high\""));
        assertTrue(evaluator.match(
                "{\"field\":\"severity\",\"op\":\"equal\",\"value\":\"high\",\"ignore_case\":true}",
                event()));
    }

    @Test
    void rejectsTooDeepNesting() {
        String child = "{\"field\":\"severity\",\"op\":\"equal\",\"value\":\"HIGH\"}";
        for (int i = 0; i < 4; i++) {
            child = "{\"logic\":\"AND\",\"conditions\":[" + child + "]}";
        }
        String conditions = child;
        assertThrows(IllegalArgumentException.class, () -> evaluator.validate(conditions));
    }

    @Test
    void rejectsTooManyConditions() {
        StringJoiner joiner = new StringJoiner(",");
        for (int i = 0; i < 51; i++) {
            joiner.add("{\"field\":\"severity\",\"op\":\"equal\",\"value\":\"HIGH\"}");
        }
        assertThrows(IllegalArgumentException.class,
                () -> evaluator.validate("{\"logic\":\"AND\",\"conditions\":[" + joiner + "]}"));
    }

    @Test
    void rejectsUnknownField() {
        assertThrows(IllegalArgumentException.class, () -> match("not_a_field", "equal", "\"x\""));
    }

    @Test
    void rejectsCidrOnNonIpField() {
        assertThrows(IllegalArgumentException.class,
                () -> match("user_name", "cidr", "\"203.0.113.0/24\""));
    }

    @Test
    void rejectsLookaroundBackreferenceAndNestedQuantifier() {
        assertThrows(IllegalArgumentException.class,
                () -> match("message", "regex", "\"(?=SQL)SQL\""));
        assertThrows(IllegalArgumentException.class,
                () -> match("message", "regex", "\"(SQL)\\\\1\""));
        assertThrows(IllegalArgumentException.class,
                () -> match("message", "regex", "\"(SQL+)+detected\""));
        assertThrows(IllegalArgumentException.class,
                () -> match("message", "regex", "\"(?>SQL)\""));
    }

    @Test
    void rejectsInAndNotInWithoutOneToHundredValues() {
        assertThrows(IllegalArgumentException.class, () -> match("severity", "in", "[]"));
        StringJoiner joiner = new StringJoiner(",", "[", "]");
        for (int i = 0; i < 101; i++) {
            joiner.add("\"v" + i + "\"");
        }
        String value = joiner.toString();
        assertThrows(IllegalArgumentException.class, () -> match("severity", "in", value));
    }

    @Test
    void rejectsInvalidRegex() {
        assertThrows(IllegalArgumentException.class, () -> match("message", "regex", "\"([a-z\""));
    }

    @Test
    void acceptsMatchAll() {
        assertDoesNotThrow(() -> evaluator.validate(
                "{\"logic\":\"AND\",\"conditions\":[{\"field\":\"event_uid\",\"op\":\"exists\",\"value\":true}]}"));
    }

    @Test
    void handlesMissingValuesDeterministically() {
        RawEvent event = event();
        event.severity = null;
        assertFalse(evaluator.match("{\"field\":\"severity\",\"op\":\"equal\",\"value\":\"HIGH\"}", event));
        assertTrue(evaluator.match("{\"field\":\"severity\",\"op\":\"exists\",\"value\":false}", event));
    }

    private boolean match(String field, String op, String valueJson) {
        return evaluator.match(
                "{\"field\":\"" + field + "\",\"op\":\"" + op + "\",\"value\":" + valueJson + "}",
                event());
    }

    private RawEvent event() {
        RawEvent event = new RawEvent();
        event.eventUid = "evt-00000001";
        event.sourceId = "waf-01";
        event.severity = "HIGH";
        event.attackStage = "INITIAL_ACCESS";
        event.srcIp = "203.0.113.10";
        event.dstIp = "10.24.8.15";
        event.srcPort = 45123;
        event.dstPort = 443;
        event.userName = "Alice";
        event.hostName = "web-01";
        event.assetId = "asset-001";
        event.assetCriticality = "HIGH";
        event.handlingStatus = "OPEN";
        event.message = "SQL injection detected";
        event.eventTime = "2026-11-25T10:00:00Z";
        event.receivedAt = "2026-11-25T10:00:02Z";
        event.ruleId = "1001";
        event.confidence = 0.92;
        return event;
    }
}
