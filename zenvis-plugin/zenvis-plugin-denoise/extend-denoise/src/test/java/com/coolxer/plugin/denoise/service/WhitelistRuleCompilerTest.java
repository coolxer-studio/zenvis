package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WhitelistRuleCompilerTest {

    @Test
    void compilesSourceWhitelistWithMultiValueIn() throws Exception {
        WhitelistRuleCompiler.CompiledRule compiled = WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.SOURCE,
                Map.of("field", "source_id", "values", List.of("waf-01", "waf-02")), null);

        assertEquals("WHITELIST_SOURCE", compiled.ruleType());
        JsonNode root = JsonSupport.readTree(compiled.conditions());
        assertEquals("AND", root.path("logic").asText());
        JsonNode leaf = root.path("conditions").get(0);
        assertEquals("source_id", leaf.path("field").asText());
        assertEquals("in", leaf.path("op").asText());
        assertEquals(2, leaf.path("value").size());
        assertEquals(List.of("waf-01", "waf-02"), compiled.ruleConfig().get("values"));
        assertTrue(compiled.summary().contains("日志源"));
    }

    @Test
    void compilesHostWhitelistWithIgnoreCase() throws Exception {
        WhitelistRuleCompiler.CompiledRule compiled = WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.HOST,
                Map.of("field", "host_name", "values", List.of("web-01"),
                        "ignore_case", true), null);

        JsonNode leaf = JsonSupport.readTree(compiled.conditions()).path("conditions").get(0);
        assertEquals("host_name", leaf.path("field").asText());
        assertTrue(leaf.path("ignore_case").asBoolean());
        assertEquals(true, compiled.ruleConfig().get("ignore_case"));
    }

    @Test
    void accountWhitelistDefaultsToUserName() throws Exception {
        WhitelistRuleCompiler.CompiledRule compiled = WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.ACCOUNT, Map.of("values", List.of("alice")), null);

        JsonNode leaf = JsonSupport.readTree(compiled.conditions()).path("conditions").get(0);
        assertEquals("user_name", leaf.path("field").asText());
        assertEquals("in", leaf.path("op").asText());
        assertEquals("user_name", compiled.ruleConfig().get("field"));
    }

    @Test
    void normalizesBareIpv4AndIpv6() {
        WhitelistRuleCompiler.CompiledRule compiled = WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.IP,
                Map.of("direction", "src", "values",
                        List.of("10.1.2.3", "2001:db8::1", "192.168.1.0/24")), null);

        assertEquals(List.of("10.1.2.3/32", "2001:db8::1/128", "192.168.1.0/24"),
                compiled.ruleConfig().get("values"));
        assertEquals("src", compiled.ruleConfig().get("direction"));
    }

    @Test
    void eitherIpDirectionCreatesOrConditions() {
        WhitelistRuleCompiler.CompiledRule compiled = WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.IP,
                Map.of("direction", "either", "values", List.of("10.0.0.0/8")), null);

        JsonNode root = JsonSupport.readTree(compiled.conditions());
        assertEquals("OR", root.path("logic").asText());
        assertEquals("src_ip", root.path("conditions").get(0).path("field").asText());
        assertEquals("dst_ip", root.path("conditions").get(1).path("field").asText());
    }

    @Test
    void ruleNameWhitelistSupportsContainsAsOr() {
        WhitelistRuleCompiler.CompiledRule compiled = WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.RULE,
                Map.of("field", "rule_name", "match", "contains",
                        "values", List.of("SQL", "XSS")), null);

        JsonNode root = JsonSupport.readTree(compiled.conditions());
        assertEquals("OR", root.path("logic").asText());
        assertEquals(2, root.path("conditions").size());
        assertEquals("contains", root.path("conditions").get(0).path("op").asText());
        assertEquals("contains", compiled.ruleConfig().get("match"));
    }

    @Test
    void eventContentWhitelistCompilesRegexAndIgnoreCase() {
        WhitelistRuleCompiler.CompiledRule compiled = WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.EVENT,
                Map.of("operator", "regex", "ignore_case", true,
                        "values", List.of("sql.*injection", "xss")), null);

        JsonNode root = JsonSupport.readTree(compiled.conditions());
        assertEquals("OR", root.path("logic").asText());
        assertEquals("message", root.path("conditions").get(0).path("field").asText());
        assertEquals("regex", root.path("conditions").get(0).path("op").asText());
        assertTrue(root.path("conditions").get(0).path("ignore_case").asBoolean());
        assertEquals("regex", compiled.ruleConfig().get("operator"));
    }

    @Test
    void customWhitelistPassesConditionsThrough() {
        String conditions = "{\"logic\":\"AND\",\"conditions\":["
                + "{\"field\":\"severity\",\"op\":\"in\",\"value\":[\"LOW\",\"INFO\"]}]}";
        WhitelistRuleCompiler.CompiledRule compiled = WhitelistRuleCompiler.compile(
                "WHITELIST_CUSTOM", Map.of("custom", true), conditions);

        assertEquals("WHITELIST_CUSTOM", compiled.ruleType());
        assertEquals(JsonSupport.readTree(conditions).toString(), compiled.conditions());
        assertEquals(true, compiled.ruleConfig().get("custom"));
        assertEquals("WHITELIST_CUSTOM", WhitelistRuleCompiler.normalizeType("whitelist_custom"));
    }

    @Test
    void compilesFingerprintAndEventUidWhitelistsWithSourceScope() throws Exception {
        String fingerprint = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";
        WhitelistRuleCompiler.CompiledRule fingerprintRule = WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.FINGERPRINT,
                Map.of("values", List.of(fingerprint), "source_id", "waf-01"), null);

        assertEquals("WHITELIST_FINGERPRINT", fingerprintRule.ruleType());
        JsonNode fingerprintRoot = JsonSupport.readTree(fingerprintRule.conditions());
        assertEquals("fingerprint",
                fingerprintRoot.path("conditions").get(0).path("field").asText());
        assertEquals("source_id",
                fingerprintRoot.path("conditions").get(1).path("field").asText());
        assertEquals("waf-01", fingerprintRule.ruleConfig().get("source_id"));

        WhitelistRuleCompiler.CompiledRule uidRule = WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.EVENT_UID,
                Map.of("values", List.of("evt-00000001")), null);
        JsonNode uidRoot = JsonSupport.readTree(uidRule.conditions());
        assertEquals("event_uid", uidRoot.path("conditions").get(0).path("field").asText());
        assertEquals(9, WhitelistRuleCompiler.TYPES.size());
    }

    @Test
    void rejectsUnknownFieldsEmptyValuesAndInvalidCidr() {
        assertThrows(ApiException.class, () -> WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.SOURCE,
                Map.of("field", "user_name", "values", List.of("alice")), null));
        assertThrows(ApiException.class, () -> WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.SOURCE,
                Map.of("field", "source_id", "values", List.of(" ")), null));
        assertThrows(ApiException.class, () -> WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.IP,
                Map.of("direction", "src", "values", List.of("999.1.1.1")), null));
        assertThrows(ApiException.class, () -> WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.IP,
                Map.of("direction", "src", "values", List.of("10.0.0.0/33")), null));
        assertThrows(ApiException.class, () -> WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.IP,
                Map.of("direction", "side", "values", List.of("10.0.0.1")), null));
        assertThrows(ApiException.class, () -> WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.FINGERPRINT,
                Map.of("values", List.of("short")), null));
    }

    @Test
    void rejectsInvalidRegexAndTooManyValues() {
        assertThrows(ApiException.class, () -> WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.EVENT,
                Map.of("operator", "regex", "values", List.of("[")), null));
        assertThrows(ApiException.class, () -> WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.EVENT,
                Map.of("operator", "contains",
                        "values", java.util.stream.IntStream.range(0, 101)
                                .mapToObj(index -> "value-" + index).toList()), null));
        assertThrows(ApiException.class, () -> WhitelistRuleCompiler.compile(
                WhitelistRuleCompiler.EVENT,
                Map.of("operator", "regex", "values", List.of("a".repeat(257))), null));
    }
}
