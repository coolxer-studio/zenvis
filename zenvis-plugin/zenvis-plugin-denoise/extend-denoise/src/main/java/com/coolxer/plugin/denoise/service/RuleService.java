package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.api.PageData;
import com.coolxer.plugin.denoise.model.ApiModels.RuleCompileRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RuleCompileResult;
import com.coolxer.plugin.denoise.model.ApiModels.RuleMarkProcessedRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RuleTestRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RuleTestResult;
import com.coolxer.plugin.denoise.model.ApiModels.RuleUpsert;
import com.coolxer.plugin.denoise.model.ApiModels.RuleView;
import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.model.EngineModels.RuleRecord;
import com.coolxer.plugin.denoise.repository.ClickHouseDenoiseRepository;
import com.coolxer.plugin.denoise.repository.RuleRepository;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.coolxer.plugin.denoise.util.TimeSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class RuleService {

    public static final Set<String> STATIC_TYPES = WhitelistRuleCompiler.TYPES;
    public static final Set<String> DYNAMIC_TYPES = Set.of("EXACT_DUPLICATE", "TIME_WINDOW_GROUP");
    private static final Set<String> STAGES = Set.of("STATIC", "DYNAMIC");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "DISABLED", "EXPIRED", "REVOKED");
    private static final Set<String> MARK_SCOPES = Set.of("EVENT", "FINGERPRINT", "BOTH");
    private static final int DEFAULT_TTL_SECONDS = 7 * 86400;
    private static final int MIN_TTL_SECONDS = 60;
    private static final int MAX_TTL_SECONDS = 365 * 86400;
    private static final String MATCH_ALL = "{\"logic\":\"AND\",\"conditions\":[{\"field\":\"event_uid\",\"op\":\"exists\",\"value\":true}]}";

    private final RuleRepository repository;
    private final ClickHouseDenoiseRepository clickHouse;
    private final FingerprintService fingerprintService;
    private final ConditionEvaluator evaluator;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public RuleService(RuleRepository repository, ClickHouseDenoiseRepository clickHouse,
                       FingerprintService fingerprintService, ConditionEvaluator evaluator,
                       AuditService auditService,
                       @Qualifier("pluginMysqlTransactionManager")
                       PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.clickHouse = clickHouse;
        this.fingerprintService = fingerprintService;
        this.evaluator = evaluator;
        this.auditService = auditService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public PageData<RuleView> search(String stage, String ruleType, Boolean enabled, String status,
                                     String keyword,
                                     int page, int perPage) {
        int safePage = Math.max(1, page);
        int safePerPage = Math.min(Math.max(1, perPage), 200);
        String typeFilter = normalizeOptional(ruleType);
        String statusFilter = normalizeStatusFilter(status);
        long total = repository.count(normalizeOptional(stage), typeFilter, enabled, statusFilter,
                keyword);
        List<RuleView> rows = repository.list(normalizeOptional(stage), typeFilter, enabled,
                        statusFilter,
                        keyword, safePerPage, (safePage - 1) * safePerPage).stream()
                .map(this::toView).toList();
        return new PageData<>(rows, total, safePage, safePerPage);
    }

    public RuleView detail(long id) {
        return toView(require(id));
    }

    public RuleView create(RuleUpsert request, AuthService.Operator operator) {
        RuleRecord record = validate(request, null);
        return transactionTemplate.execute(status -> {
            RuleView created = toView(repository.insert(record, operator.id()));
            auditService.record(operator, "RULE_CREATE", "RULE", String.valueOf(created.id()),
                    null, created, null);
            return created;
        });
    }

    public RuleView update(long id, RuleUpsert request, AuthService.Operator operator) {
        RuleRecord existing = require(id);
        if ("REVOKED".equals(status(existing))) {
            throw ApiException.conflict("规则已撤销，不能继续修改");
        }
        RuleView before = toView(existing);
        RuleRecord record = validate(request, existing);
        return transactionTemplate.execute(status -> {
            RuleRecord updated = repository.update(id, record, operator.id());
            if (updated == null) {
                throw ApiException.notFound("规则不存在");
            }
            RuleView after = toView(updated);
            auditService.record(operator, "RULE_UPDATE", "RULE", String.valueOf(id), before, after, null);
            return after;
        });
    }

    public RuleView setEnabled(long id, boolean enabled, AuthService.Operator operator) {
        RuleRecord existing = require(id);
        if ("REVOKED".equals(status(existing))) {
            throw ApiException.conflict("规则已撤销，不能重新启用或停用");
        }
        RuleView before = toView(existing);
        return transactionTemplate.execute(status -> {
            if (!repository.setEnabled(id, enabled, operator.id())) {
                throw ApiException.notFound("规则不存在");
            }
            RuleView after = detail(id);
            auditService.record(operator, enabled ? "RULE_ENABLE" : "RULE_DISABLE", "RULE",
                    String.valueOf(id), before, after, null);
            return after;
        });
    }

    public RuleView reorder(long id, int priority, AuthService.Operator operator) {
        if (priority < 0 || priority > 10000) {
            throw ApiException.badRequest("priority 必须在 0 到 10000 之间");
        }
        RuleRecord existing = require(id);
        if ("REVOKED".equals(status(existing))) {
            throw ApiException.conflict("规则已撤销，不能调整优先级");
        }
        RuleView before = toView(existing);
        return transactionTemplate.execute(status -> {
            if (!repository.reorder(id, priority, operator.id())) {
                throw ApiException.notFound("规则不存在");
            }
            RuleView after = detail(id);
            auditService.record(operator, "RULE_REORDER", "RULE", String.valueOf(id), before,
                    after, "priority=" + priority);
            return after;
        });
    }

    public void delete(long id, AuthService.Operator operator) {
        RuleView before = detail(id);
        transactionTemplate.executeWithoutResult(status -> {
            if (!repository.softDelete(id, operator.id())) {
                throw ApiException.notFound("规则不存在");
            }
            auditService.record(operator, "RULE_DELETE", "RULE", String.valueOf(id), before, null, null);
        });
    }

    public RuleView revoke(long id, AuthService.Operator operator) {
        RuleRecord existing = require(id);
        if (!"STATIC".equals(existing.stage)) {
            throw ApiException.badRequest("只有静态规则支持撤销");
        }
        if ("REVOKED".equals(status(existing))) {
            throw ApiException.conflict("规则已撤销");
        }
        RuleView before = toView(existing);
        return transactionTemplate.execute(status -> {
            if (!repository.revoke(id, operator.id())) {
                throw ApiException.conflict("规则已撤销或不存在");
            }
            RuleView after = detail(id);
            auditService.record(operator, "RULE_REVOKE", "RULE", String.valueOf(id),
                    before, after, null);
            return after;
        });
    }

    public List<RuleView> markProcessed(RuleMarkProcessedRequest request,
                                        AuthService.Operator operator) {
        if (request == null || request.eventUid() == null || request.eventUid().isBlank()) {
            throw ApiException.badRequest("event_uid 不能为空");
        }
        String eventUid = request.eventUid().trim();
        RawEvent event = clickHouse.findEvent(eventUid);
        if (event == null) {
            throw ApiException.notFound("原始事件不存在或已超过 90 天保留期");
        }
        String scope = request.scope() == null || request.scope().isBlank()
                ? "BOTH" : request.scope().trim().toUpperCase(Locale.ROOT);
        if (!MARK_SCOPES.contains(scope)) {
            throw ApiException.badRequest("scope 只能是 EVENT、FINGERPRINT 或 BOTH");
        }
        String reason = request.reason() == null || request.reason().isBlank()
                ? "人工标记已处理" : request.reason().trim();
        if (reason.length() > 500) {
            throw ApiException.badRequest("reason 不能超过 500 个字符");
        }
        Boolean permanent = request.permanent() == null ? Boolean.FALSE : request.permanent();
        Integer ttlSeconds = request.ttlSeconds();
        if (!permanent && ttlSeconds == null) {
            ttlSeconds = DEFAULT_TTL_SECONDS;
        }
        String fingerprint = fingerprintService.fingerprint(event);
        List<RuleUpsert> requests = new ArrayList<>();
        if ("EVENT".equals(scope) || "BOTH".equals(scope)) {
            requests.add(processedRule(WhitelistRuleCompiler.EVENT_UID, "事件UID",
                    eventUid, event.sourceId, reason, ttlSeconds, permanent));
        }
        if ("FINGERPRINT".equals(scope) || "BOTH".equals(scope)) {
            requests.add(processedRule(WhitelistRuleCompiler.FINGERPRINT, "事件指纹",
                    fingerprint, event.sourceId, reason, ttlSeconds, permanent));
        }
        return transactionTemplate.execute(status -> {
            List<RuleView> views = new ArrayList<>();
            for (RuleUpsert item : requests) {
                RuleRecord record = validate(item, null);
                RuleView view = toView(repository.insert(record, operator.id()));
                auditService.record(operator, "RULE_MARK_PROCESSED", "RULE",
                        String.valueOf(view.id()), null, view,
                        "event_uid=" + eventUid + ", scope=" + scope);
                views.add(view);
            }
            return views;
        });
    }

    public Map<String, Object> validateConditions(String conditions) {
        evaluator.validate(conditions);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("valid", true);
        return result;
    }

    public RuleCompileResult compile(RuleCompileRequest request) {
        if (request == null) {
            throw ApiException.badRequest("请求体不能为空");
        }
        WhitelistRuleCompiler.CompiledRule compiled = WhitelistRuleCompiler.compile(
                request.ruleType(), ruleConfig(request.ruleConfig(), request.matchField(),
                        request.values(), request.direction(), request.operator(), request.matchMode(),
                        request.ignoreCase(), request.sourceId()),
                request.conditions());
        try {
            evaluator.validate(compiled.conditions());
        } catch (IllegalArgumentException exception) {
            throw ApiException.badRequest(exception.getMessage());
        }
        return new RuleCompileResult(compiled.ruleType(), compiled.conditions(),
                compiled.ruleConfig(), compiled.summary());
    }

    public RuleTestResult test(RuleTestRequest request) {
        if (request == null) {
            throw ApiException.badRequest("请求体不能为空");
        }
        String conditions = request.conditions() == null || request.conditions().isBlank()
                ? MATCH_ALL : request.conditions();
        evaluator.validate(conditions);
        Map<String, Object> eventMap = request.event();
        RawEvent event = toEvent(eventMap);
        Map<String, Object> extraFields = Map.of(
                "fingerprint", text(eventMap, "fingerprint"));
        long started = System.nanoTime();
        boolean matched = evaluator.match(conditions, event, extraFields);
        long elapsed = (System.nanoTime() - started) / 1000L;
        return new RuleTestResult(matched, matched ? "条件命中" : "条件未命中", elapsed);
    }

    public List<RuleRecord> enabled(String stage) {
        return repository.listEnabled(stage);
    }

    private RuleRecord validate(RuleUpsert request, RuleRecord existing) {
        if (request == null) {
            throw ApiException.badRequest("请求体不能为空");
        }
        String ruleType = WhitelistRuleCompiler.normalizeType(request.ruleType());
        if (!STATIC_TYPES.contains(ruleType) && !DYNAMIC_TYPES.contains(ruleType)) {
            throw ApiException.badRequest("rule_type 只能是 9 类静态白名单、EXACT_DUPLICATE 或 TIME_WINDOW_GROUP");
        }
        String stage = request.stage() == null || request.stage().isBlank()
                ? (STATIC_TYPES.contains(ruleType) ? "STATIC" : "DYNAMIC")
                : upper(request.stage());
        if (!STAGES.contains(stage)) {
            throw ApiException.badRequest("stage 只能是 STATIC 或 DYNAMIC");
        }
        if ("STATIC".equals(stage) != STATIC_TYPES.contains(ruleType)) {
            throw ApiException.badRequest("stage 与 rule_type 不匹配");
        }
        String name = required(request.name(), "name", 120);
        String description = optional(request.description(), 1000);
        String conditions = request.conditions() == null ? "" : request.conditions().trim();
        String ruleConfig = null;
        if ("STATIC".equals(stage)) {
            WhitelistRuleCompiler.CompiledRule compiled = WhitelistRuleCompiler.compile(
                    ruleType, ruleConfig(request.ruleConfig(), request.matchField(),
                            request.values(), request.direction(), request.operator(), request.matchMode(),
                            request.ignoreCase(), request.sourceId()),
                    conditions);
            conditions = compiled.conditions();
            ruleConfig = JsonSupport.write(compiled.ruleConfig());
        } else if (conditions.isEmpty()) {
            conditions = MATCH_ALL;
        }
        try {
            evaluator.validate(conditions);
        } catch (IllegalArgumentException exception) {
            throw ApiException.badRequest(exception.getMessage());
        }
        int priority = request.priority() == null ? 100 : request.priority();
        if (priority < 0 || priority > 10000) {
            throw ApiException.badRequest("priority 必须在 0 到 10000 之间");
        }
        Integer windowSeconds = null;
        String groupBy = null;
        if ("DYNAMIC".equals(stage)) {
            windowSeconds = request.windowSeconds() == null ? 300 : request.windowSeconds();
            if (windowSeconds < 30 || windowSeconds > 86400) {
                throw ApiException.badRequest("window_seconds 必须在 30 到 86400 之间");
            }
            if ("TIME_WINDOW_GROUP".equals(ruleType)) {
                groupBy = validateGroupBy(request.groupBy());
            }
        }
        RuleRecord record = new RuleRecord();
        record.stage = stage;
        record.ruleType = ruleType;
        record.name = name;
        record.description = description;
        record.conditions = JsonSupport.readTree(conditions).toString();
        record.ruleConfig = ruleConfig;
        record.priority = priority;
        record.windowSeconds = windowSeconds;
        record.groupBy = groupBy;
        record.enabled = request.enabled() == null || request.enabled();
        applyLifecycle(record, request, existing);
        return record;
    }

    private void applyLifecycle(RuleRecord record, RuleUpsert request, RuleRecord existing) {
        if (!"STATIC".equals(record.stage)) {
            record.permanent = true;
            record.expiresAt = null;
            return;
        }
        if (request.permanent() != null) {
            record.permanent = request.permanent();
            record.expiresAt = record.permanent ? null : expiresAt(request.ttlSeconds());
            return;
        }
        if (request.ttlSeconds() != null) {
            record.permanent = false;
            record.expiresAt = expiresAt(request.ttlSeconds());
            return;
        }
        if (existing != null) {
            record.permanent = existing.permanent;
            record.expiresAt = existing.expiresAt;
            return;
        }
        record.permanent = true;
        record.expiresAt = null;
    }

    private String expiresAt(Integer ttlSeconds) {
        int seconds = ttlSeconds == null ? DEFAULT_TTL_SECONDS : ttlSeconds;
        if (seconds < MIN_TTL_SECONDS || seconds > MAX_TTL_SECONDS) {
            throw ApiException.badRequest("ttl_seconds 必须在 60 到 31536000 之间，或设置 permanent=true");
        }
        return TimeSupport.rfc3339(Instant.now().plusSeconds(seconds));
    }

    private String validateGroupBy(String value) {
        if (value == null || value.isBlank()) {
            throw ApiException.badRequest("TIME_WINDOW_GROUP 规则必须选择 1–8 个 group_by 字段");
        }
        Set<String> fields = new LinkedHashSet<>();
        for (String raw : value.split(",")) {
            String field = raw.trim();
            if (field.isEmpty()) {
                continue;
            }
            if (!RuleFields.GROUP_FIELDS.contains(field)) {
                throw ApiException.badRequest("不支持的 group_by 字段: " + field);
            }
            fields.add(field);
        }
        if (fields.isEmpty() || fields.size() > 8) {
            throw ApiException.badRequest("group_by 必须包含 1–8 个白名单字段");
        }
        return String.join(",", fields);
    }

    private RawEvent toEvent(Map<String, Object> map) {
        RawEvent event = new RawEvent();
        if (map == null) {
            return event;
        }
        event.eventUid = text(map, "event_uid");
        event.sourceId = text(map, "source_id");
        event.sourceName = text(map, "source_name");
        event.product = text(map, "product");
        event.vendor = text(map, "vendor");
        event.logType = text(map, "log_type");
        event.eventId = text(map, "event_id");
        event.eventTime = text(map, "event_time");
        event.receivedAt = text(map, "received_at");
        event.severity = defaultText(map, "severity", "UNKNOWN");
        event.category = text(map, "category");
        event.ruleId = text(map, "rule_id");
        event.ruleName = text(map, "rule_name");
        event.attackStage = defaultText(map, "attack_stage", "UNKNOWN");
        event.srcIp = text(map, "src_ip");
        event.srcPort = integer(map.get("src_port"));
        event.dstIp = text(map, "dst_ip");
        event.dstPort = integer(map.get("dst_port"));
        event.userName = text(map, "user_name");
        event.hostName = text(map, "host_name");
        event.assetId = text(map, "asset_id");
        event.assetCriticality = defaultText(map, "asset_criticality", "UNKNOWN");
        event.action = text(map, "action");
        event.outcome = text(map, "outcome");
        event.handlingStatus = defaultText(map, "handling_status", "UNKNOWN");
        event.confidence = decimal(map.get("confidence"));
        event.message = text(map, "message");
        event.rawPayload = text(map, "raw_payload");
        return event;
    }

    private RuleView toView(RuleRecord record) {
        return new RuleView(record.id, record.stage, record.ruleType, record.name, record.description,
                record.conditions,
                record.ruleConfig == null || record.ruleConfig.isBlank()
                        ? null : JsonSupport.readMap(record.ruleConfig),
                record.priority, record.windowSeconds, record.groupBy,
                record.enabled, record.permanent, record.expiresAt, record.revokedAt,
                status(record), record.createTime, record.updateTime);
    }

    private String status(RuleRecord record) {
        if (record.revokedAt != null && !record.revokedAt.isBlank()) {
            return "REVOKED";
        }
        if (("STATIC".equals(record.stage) || "DYNAMIC".equals(record.stage))
                && !record.permanent && record.expiresAt != null && !record.expiresAt.isBlank()) {
            Instant expiration = TimeSupport.parse(record.expiresAt);
            if (expiration != null && !expiration.isAfter(Instant.now())) {
                return "EXPIRED";
            }
        }
        return record.enabled ? "ACTIVE" : "DISABLED";
    }

    private RuleUpsert processedRule(String type, String label, String value, String sourceId,
                                     String reason, Integer ttlSeconds, Boolean permanent) {
        String suffix = value.length() > 16 ? value.substring(0, 16) : value;
        return new RuleUpsert("STATIC", type, "人工已处理-" + label + "-" + suffix,
                reason, null, null, null, List.of(value), null, null, null, false,
                0, null, null, true, sourceId, ttlSeconds, permanent);
    }

    private RuleRecord require(long id) {
        RuleRecord record = repository.findById(id);
        if (record == null) {
            throw ApiException.notFound("规则不存在");
        }
        return record;
    }

    private String text(Map<String, Object> map, String key) {
        Object value = map == null ? null : map.get(key);
        return value == null ? "" : String.valueOf(value).trim();
    }

    private String defaultText(Map<String, Object> map, String key, String fallback) {
        String value = text(map, key);
        return value.isEmpty() ? fallback : value.toUpperCase(Locale.ROOT);
    }

    private Integer integer(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return value == null ? null : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private Double decimal(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return value == null ? null : Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeOptional(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private Map<String, Object> ruleConfig(Map<String, Object> explicit, String field,
                                           java.util.List<String> values, String direction,
                                           String operator, String matchMode, Boolean ignoreCase,
                                           String sourceId) {
        if (explicit != null && !explicit.isEmpty()) {
            return explicit;
        }
        Map<String, Object> config = new LinkedHashMap<>();
        if (field != null && !field.isBlank()) {
            config.put("field", field);
        }
        if (values != null && !values.isEmpty()) {
            config.put("values", values);
        }
        if (direction != null && !direction.isBlank()) {
            config.put("direction", direction);
        }
        if (operator != null && !operator.isBlank()) {
            config.put("operator", operator);
        }
        if (matchMode != null && !matchMode.isBlank()) {
            config.put("match", matchMode);
        }
        if (ignoreCase != null) {
            config.put("ignore_case", ignoreCase);
        }
        if (sourceId != null && !sourceId.isBlank()) {
            config.put("source_id", sourceId.trim());
        }
        return config;
    }

    private String normalizeStatusFilter(String value) {
        String normalized = normalizeOptional(value);
        if (normalized == null) {
            return null;
        }
        if (!STATUSES.contains(normalized)) {
            throw ApiException.badRequest("status 只能是 ACTIVE、DISABLED、EXPIRED 或 REVOKED");
        }
        return normalized;
    }

    private String required(String value, String field, int max) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty()) {
            throw ApiException.badRequest(field + " 不能为空");
        }
        if (normalized.length() > max) {
            throw ApiException.badRequest(field + " 不能超过 " + max + " 个字符");
        }
        return normalized;
    }

    private String optional(String value, int max) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.length() > max) {
            throw ApiException.badRequest("description 不能超过 " + max + " 个字符");
        }
        return normalized;
    }
}
