package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.model.ApiModels.RuleCompileRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RuleCompileResult;
import com.coolxer.plugin.denoise.model.ApiModels.RuleMarkProcessedRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RuleUpsert;
import com.coolxer.plugin.denoise.model.ApiModels.RuleView;
import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.model.EngineModels.RuleRecord;
import com.coolxer.plugin.denoise.repository.ClickHouseDenoiseRepository;
import com.coolxer.plugin.denoise.repository.RuleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RuleServiceTest {

    private RuleRepository repository;
    private ClickHouseDenoiseRepository clickHouse;
    private RuleService service;

    @BeforeEach
    void setUp() {
        repository = mock(RuleRepository.class);
        clickHouse = mock(ClickHouseDenoiseRepository.class);
        AuditService auditService = mock(AuditService.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        service = new RuleService(repository, clickHouse, new FingerprintService(),
                new ConditionEvaluator(), auditService, transactionManager);
    }

    @Test
    void typedRuleCompilesConditionsAndPersistsRuleConfig() {
        when(repository.insert(any(RuleRecord.class), anyString()))
                .thenAnswer(invocation -> {
                    RuleRecord record = invocation.getArgument(0);
                    record.id = 11;
                    return record;
                });
        RuleUpsert request = new RuleUpsert("STATIC", "WHITELIST_IP", "内网来源", "",
                null, null, null, List.of("10.0.0.0/8"), "src", null, null, null,
                10, null, null, true, null, null, null);

        RuleView view = service.create(request, AuthService.Operator.system());

        assertEquals("WHITELIST_IP", view.ruleType());
        assertTrue(view.conditions().contains("10.0.0.0/8"));
        assertNotNull(view.ruleConfig());
        assertEquals(List.of("10.0.0.0/8"), view.ruleConfig().get("values"));
        assertEquals("src", view.ruleConfig().get("direction"));
    }

    @Test
    void ruleConfigRoundTripsThroughView() {
        RuleRecord record = new RuleRecord();
        record.id = 12;
        record.stage = "STATIC";
        record.ruleType = "WHITELIST_EVENT";
        record.name = "事件内容";
        record.conditions = "{\"logic\":\"AND\",\"conditions\":[]}";
        record.ruleConfig = "{\"operator\":\"contains\",\"values\":[\"SQL\"],"
                + "\"ignore_case\":true}";
        record.priority = 20;
        record.enabled = true;
        when(repository.findById(12)).thenReturn(record);

        RuleView view = service.detail(12);

        assertEquals("contains", view.ruleConfig().get("operator"));
        assertEquals(List.of("SQL"), view.ruleConfig().get("values"));
        assertEquals(true, view.ruleConfig().get("ignore_case"));
    }

    @Test
    void unknownRuleTypeIsRejected() {
        RuleUpsert request = new RuleUpsert("STATIC", "UNKNOWN", "未知规则", "",
                "{\"logic\":\"AND\",\"conditions\":[]}", null, null, null, null, null,
                null, null, 10, null, null, true, null, null, null);

        assertThrows(ApiException.class,
                () -> service.create(request, AuthService.Operator.system()));
    }

    @Test
    void compileUsesStructuredConfigAndFlatFields() {
        RuleCompileResult ip = service.compile(new RuleCompileRequest("WHITELIST_IP",
                Map.of("direction", "either", "values", List.of("10.1.2.3")),
                null, null, null, null, null, null, null, null));
        assertTrue(ip.conditions().contains("src_ip"));
        assertTrue(ip.conditions().contains("dst_ip"));
        assertEquals(List.of("10.1.2.3/32"), ip.ruleConfig().get("values"));
        assertTrue(ip.summary().contains("IP/网段"));

        RuleCompileResult flat = service.compile(new RuleCompileRequest("WHITELIST_EVENT",
                null, null, "message", List.of("SQL"), null, "contains", null, true, null));
        assertTrue(flat.conditions().contains("\"ignore_case\":true"));
        assertEquals("contains", flat.ruleConfig().get("operator"));
    }

    @Test
    void compileRejectsInvalidRegex() {
        assertThrows(ApiException.class, () -> service.compile(new RuleCompileRequest(
                "WHITELIST_EVENT", Map.of("operator", "regex", "values", List.of("[")),
                null, null, null, null, null, null, null, null)));
    }

    @Test
    void compileRejectsUnknownRuleType() {
        assertThrows(ApiException.class, () -> service.compile(new RuleCompileRequest(
                "UNKNOWN", Map.of("values", List.of("x")),
                null, null, null, null, null, null, null, null)));
    }

    @Test
    void staticRuleDefaultsToPermanentAndSupportsTtl() {
        when(repository.insert(any(RuleRecord.class), anyString()))
                .thenAnswer(invocation -> {
                    RuleRecord record = invocation.getArgument(0);
                    record.id = 21;
                    return record;
                });
        RuleUpsert permanent = new RuleUpsert("STATIC", "WHITELIST_ACCOUNT", "账号", "",
                null, null, null, List.of("alice"), null, null, null, null,
                10, null, null, true, null, null, null);
        RuleView permanentView = service.create(permanent, AuthService.Operator.system());
        assertEquals(true, permanentView.permanent());
        assertNull(permanentView.expiresAt());
        assertEquals("ACTIVE", permanentView.status());

        RuleUpsert ttl = new RuleUpsert("STATIC", "WHITELIST_ACCOUNT", "临时账号", "",
                null, null, null, List.of("bob"), null, null, null, null,
                10, null, null, true, null, 3600, false);
        RuleView ttlView = service.create(ttl, AuthService.Operator.system());
        assertEquals(false, ttlView.permanent());
        assertNotNull(ttlView.expiresAt());
        assertEquals("ACTIVE", ttlView.status());
    }

    @Test
    void revokedRuleIsTerminal() {
        RuleRecord active = new RuleRecord();
        active.id = 31;
        active.stage = "STATIC";
        active.ruleType = "WHITELIST_SOURCE";
        active.name = "规则";
        active.enabled = true;
        active.permanent = true;
        RuleRecord revoked = new RuleRecord();
        revoked.id = 31;
        revoked.stage = "STATIC";
        revoked.ruleType = "WHITELIST_SOURCE";
        revoked.name = "规则";
        revoked.enabled = false;
        revoked.permanent = true;
        revoked.revokedAt = "2026-11-29T10:00:00Z";
        when(repository.findById(31)).thenReturn(active, revoked);
        when(repository.revoke(eq(31L), anyString())).thenReturn(true);

        RuleView view = service.revoke(31, AuthService.Operator.system());

        assertEquals("REVOKED", view.status());
        assertThrows(ApiException.class, () -> service.setEnabled(31, true,
                AuthService.Operator.system()));
    }

    @Test
    void revokedRuleRejectsUpdateEnableAndReorder() {
        RuleRecord revoked = new RuleRecord();
        revoked.id = 32;
        revoked.stage = "STATIC";
        revoked.ruleType = "WHITELIST_SOURCE";
        revoked.name = "已撤销规则";
        revoked.enabled = false;
        revoked.permanent = true;
        revoked.revokedAt = "2026-11-29T10:00:00Z";
        when(repository.findById(32)).thenReturn(revoked);

        assertThrows(ApiException.class,
                () -> service.update(32, null, AuthService.Operator.system()));
        assertThrows(ApiException.class,
                () -> service.setEnabled(32, true, AuthService.Operator.system()));
        assertThrows(ApiException.class,
                () -> service.reorder(32, 5, AuthService.Operator.system()));
    }

    @Test
    void expiredTtlRuleReportsExpiredStatus() {
        RuleRecord expired = new RuleRecord();
        expired.id = 33;
        expired.stage = "STATIC";
        expired.ruleType = "WHITELIST_ACCOUNT";
        expired.name = "已过期规则";
        expired.enabled = true;
        expired.permanent = false;
        expired.expiresAt = "2020-01-01T00:00:00Z";
        when(repository.findById(33)).thenReturn(expired);

        RuleView view = service.detail(33);

        assertEquals("EXPIRED", view.status());
    }

    @Test
    void updateWithoutLifecycleFieldsPreservesExpiry() {
        RuleRecord existing = new RuleRecord();
        existing.id = 34;
        existing.stage = "STATIC";
        existing.ruleType = "WHITELIST_ACCOUNT";
        existing.name = "临时账号";
        existing.conditions = "{\"logic\":\"AND\",\"conditions\":[]}";
        existing.priority = 10;
        existing.enabled = true;
        existing.permanent = false;
        existing.expiresAt = "2099-01-01T00:00:00Z";
        when(repository.findById(34)).thenReturn(existing);
        when(repository.update(eq(34L), any(RuleRecord.class), anyString()))
                .thenAnswer(invocation -> {
                    RuleRecord record = invocation.getArgument(1);
                    record.id = 34;
                    return record;
                });
        RuleUpsert request = new RuleUpsert("STATIC", "WHITELIST_ACCOUNT", "临时账号-改名", "",
                null, null, null, List.of("alice"), null, null, null, null,
                10, null, null, true, null, null, null);

        RuleView view = service.update(34, request, AuthService.Operator.system());

        assertEquals("2099-01-01T00:00:00Z", view.expiresAt());
        assertFalse(view.permanent());
        assertEquals("ACTIVE", view.status());
    }

    @Test
    void fingerprintRuleCompilesSourceScope() {
        RuleCompileResult result = service.compile(new RuleCompileRequest(
                "WHITELIST_FINGERPRINT", null, null, null,
                List.of("abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789"),
                null, null, null, false, "waf-01"));

        assertTrue(result.conditions().contains("\"field\":\"fingerprint\""));
        assertTrue(result.conditions().contains("\"field\":\"source_id\""));
        assertEquals("waf-01", result.ruleConfig().get("source_id"));
    }

    @Test
    void markProcessedCreatesFingerprintAndEventUidRules() {
        RawEvent event = new RawEvent();
        event.eventUid = "evt-00000001";
        event.sourceId = "waf-01";
        event.eventTime = "2026-11-25T10:00:00Z";
        event.receivedAt = "2026-11-25T10:00:02Z";
        event.message = "SQL injection detected";
        when(clickHouse.findEvent("evt-00000001")).thenReturn(event);
        when(repository.insert(any(RuleRecord.class), anyString()))
                .thenAnswer(invocation -> {
                    RuleRecord record = invocation.getArgument(0);
                    record.id = record.ruleType.endsWith("FINGERPRINT") ? 41 : 42;
                    return record;
                });

        List<RuleView> views = service.markProcessed(new RuleMarkProcessedRequest(
                "evt-00000001", "BOTH", 3600, false, "已确认"), AuthService.Operator.system());

        assertEquals(2, views.size());
        assertTrue(views.stream().anyMatch(view -> "WHITELIST_FINGERPRINT".equals(view.ruleType())));
        assertTrue(views.stream().anyMatch(view -> "WHITELIST_EVENT_UID".equals(view.ruleType())));
        assertFalse(views.get(0).permanent());
        assertNotNull(views.get(0).expiresAt());
    }
}
