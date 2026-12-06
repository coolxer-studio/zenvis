package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.api.PageData;
import com.coolxer.plugin.denoise.model.ApiModels.ScoreProfileUpsert;
import com.coolxer.plugin.denoise.model.ApiModels.ScoreProfileView;
import com.coolxer.plugin.denoise.model.EngineModels.ScoreProfileRecord;
import com.coolxer.plugin.denoise.repository.ScoreProfileRepository;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ScoreProfileService {

    public static final String DEFAULT_WEIGHTS =
            "{\"severity\":30,\"confidence\":20,\"asset_criticality\":15,\"attack_stage\":15,\"frequency\":10,\"breadth\":10}";
    public static final String DEFAULT_MAPPINGS =
            "{\"confidence_default\":0.5,"
                    + "\"severity\":{\"CRITICAL\":30,\"HIGH\":24,\"MEDIUM\":15,\"LOW\":6,\"INFO\":0,\"UNKNOWN\":8},"
                    + "\"asset_criticality\":{\"CRITICAL\":15,\"HIGH\":12,\"MEDIUM\":8,\"LOW\":3,\"UNKNOWN\":5},"
                    + "\"attack_stage\":{\"INITIAL_ACCESS\":15,\"CREDENTIAL_ACCESS\":15,\"EXFILTRATION\":15,"
                    + "\"IMPACT\":15,\"EXECUTION\":14,\"PRIVILEGE_ESCALATION\":14,\"LATERAL_MOVEMENT\":14,"
                    + "\"COMMAND_AND_CONTROL\":14,\"PERSISTENCE\":13,\"DEFENSE_EVASION\":10,\"COLLECTION\":10,"
                    + "\"DISCOVERY\":8,\"RECON\":5,\"UNKNOWN\":3},"
                    + "\"frequency\":[{\"min\":1,\"max\":1,\"score\":0},{\"min\":2,\"max\":4,\"score\":3},"
                    + "{\"min\":5,\"max\":19,\"score\":6},{\"min\":20,\"max\":99,\"score\":8},"
                    + "{\"min\":100,\"max\":null,\"score\":10}],"
                    + "\"breadth\":[{\"min\":1,\"max\":1,\"score\":0},{\"min\":2,\"max\":4,\"score\":3},"
                    + "{\"min\":5,\"max\":9,\"score\":6},{\"min\":10,\"max\":19,\"score\":8},"
                    + "{\"min\":20,\"max\":null,\"score\":10}]}";
    public static final String DEFAULT_THRESHOLDS = "{\"p0\":85,\"p1\":70,\"p2\":50}";

    private final ScoreProfileRepository repository;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public ScoreProfileService(ScoreProfileRepository repository, AuditService auditService,
                               @Qualifier("pluginMysqlTransactionManager")
                               PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.auditService = auditService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public PageData<ScoreProfileView> search(int page, int perPage) {
        int safePage = Math.max(1, page);
        int safePerPage = Math.min(Math.max(1, perPage), 200);
        long total = repository.count();
        List<ScoreProfileView> rows = repository.list(safePerPage, (safePage - 1) * safePerPage)
                .stream().map(this::toView).toList();
        return new PageData<>(rows, total, safePage, safePerPage);
    }

    public ScoreProfileView detail(long id) {
        return toView(require(id));
    }

    public ScoreProfileView create(ScoreProfileUpsert request, AuthService.Operator operator) {
        ScoreProfileRecord record = validate(request);
        return transactionTemplate.execute(status -> {
            ScoreProfileRecord inserted = repository.insert(record, operator.id());
            if (record.active) {
                repository.activate(inserted.id, operator.id());
                inserted = repository.findById(inserted.id);
            }
            ScoreProfileView created = toView(inserted);
            auditService.record(operator, "SCORE_PROFILE_CREATE", "SCORE_PROFILE",
                    String.valueOf(created.id()), null, created, null);
            return created;
        });
    }

    public ScoreProfileView update(long id, ScoreProfileUpsert request, AuthService.Operator operator) {
        ScoreProfileView before = detail(id);
        ScoreProfileRecord record = validate(request);
        return transactionTemplate.execute(status -> {
            ScoreProfileRecord updated = repository.update(id, record, operator.id());
            if (updated == null) {
                throw ApiException.notFound("评分 Profile 不存在");
            }
            ScoreProfileView after = toView(updated);
            auditService.record(operator, "SCORE_PROFILE_UPDATE", "SCORE_PROFILE",
                    String.valueOf(id), before, after, null);
            return after;
        });
    }

    public ScoreProfileView activate(long id, AuthService.Operator operator) {
        ScoreProfileView before = detail(id);
        return transactionTemplate.execute(status -> {
            if (!repository.activate(id, operator.id())) {
                throw ApiException.notFound("评分 Profile 不存在");
            }
            ScoreProfileView after = detail(id);
            auditService.record(operator, "SCORE_PROFILE_ACTIVATE", "SCORE_PROFILE",
                    String.valueOf(id), before, after, null);
            return after;
        });
    }

    public void delete(long id, AuthService.Operator operator) {
        ScoreProfileView before = detail(id);
        transactionTemplate.executeWithoutResult(status -> {
            if (!repository.delete(id, operator.id())) {
                throw ApiException.notFound("评分 Profile 不存在");
            }
            auditService.record(operator, "SCORE_PROFILE_DELETE", "SCORE_PROFILE",
                    String.valueOf(id), before, null, null);
        });
    }

    public ScoreProfileRecord active() {
        return repository.active();
    }

    private ScoreProfileRecord validate(ScoreProfileUpsert request) {
        if (request == null) {
            throw ApiException.badRequest("请求体不能为空");
        }
        String name = required(request.name(), "name", 120);
        String description = optional(request.description(), 1000);
        ObjectNode weights = object(request.weights(), DEFAULT_WEIGHTS, "weights");
        double sum = 0;
        for (String key : List.of("severity", "confidence", "asset_criticality", "attack_stage", "frequency", "breadth")) {
            JsonNode value = weights.get(key);
            if (value == null || !value.isNumber() || value.asDouble() < 0) {
                throw ApiException.badRequest("weights." + key + " 必须是大于等于 0 的数字");
            }
            sum += value.asDouble();
        }
        if (Math.abs(sum - 100.0) > 0.001) {
            throw ApiException.badRequest("weights 六维合计必须为 100，当前为 " + sum);
        }
        ObjectNode mappings = object(request.mappings(), DEFAULT_MAPPINGS, "mappings");
        validateMappings(mappings);
        ObjectNode thresholds = object(request.thresholds(), DEFAULT_THRESHOLDS, "thresholds");
        double p0 = number(thresholds, "p0", 85);
        double p1 = number(thresholds, "p1", 70);
        double p2 = number(thresholds, "p2", 50);
        if (!(p0 > p1 && p1 > p2 && p2 >= 0 && p0 <= 100)) {
            throw ApiException.badRequest("thresholds 必须满足 p0 > p1 > p2 且都在 0–100 之间");
        }
        ScoreProfileRecord record = new ScoreProfileRecord();
        record.name = name;
        record.description = description;
        record.weights = weights.toString();
        record.mappings = mappings.toString();
        record.thresholds = thresholds.toString();
        record.active = request.active() != null && request.active();
        return record;
    }

    private void validateMappings(ObjectNode mappings) {
        JsonNode confidenceDefault = mappings.get("confidence_default");
        if (confidenceDefault != null
                && (!confidenceDefault.isNumber()
                || confidenceDefault.asDouble() < 0
                || confidenceDefault.asDouble() > 1)) {
            throw ApiException.badRequest("mappings.confidence_default 必须在 0 到 1 之间");
        }
        for (String section : List.of("severity", "asset_criticality", "attack_stage")) {
            JsonNode node = mappings.get(section);
            if (node == null || !node.isObject() || node.isEmpty()) {
                throw ApiException.badRequest("mappings." + section + " 必须是非空对象");
            }
            node.fields().forEachRemaining(entry -> {
                if (!entry.getValue().isNumber()) {
                    throw ApiException.badRequest("mappings." + section + "." + entry.getKey() + " 必须是数字");
                }
            });
        }
        for (String section : List.of("frequency", "breadth")) {
            JsonNode node = mappings.get(section);
            if (node == null || !node.isArray() || node.isEmpty()) {
                throw ApiException.badRequest("mappings." + section + " 必须是非空数组");
            }
            for (JsonNode bucket : node) {
                if (!bucket.isObject() || !bucket.has("score")
                        || !bucket.get("score").isNumber()) {
                    throw ApiException.badRequest("mappings." + section + " 每个分段必须包含数字 score");
                }
            }
        }
    }

    private ObjectNode object(String json, String fallback, String field) {
        String value = json == null || json.isBlank() ? fallback : json;
        try {
            JsonNode node = JsonSupport.mapper().readTree(value);
            if (!node.isObject()) {
                throw ApiException.badRequest(field + " 必须是 JSON 对象");
            }
            ObjectNode result = (ObjectNode) node.deepCopy();
            if (json == null || json.isBlank()) {
                return result;
            }
            ObjectNode defaults = (ObjectNode) JsonSupport.mapper().readTree(fallback);
            defaults.setAll(result);
            return defaults;
        } catch (ApiException exception) {
            throw exception;
        } catch (Exception exception) {
            throw ApiException.badRequest(field + " 不是合法 JSON 对象");
        }
    }

    private double number(ObjectNode node, String field, double fallback) {
        JsonNode value = node.get(field);
        return value == null || !value.isNumber() ? fallback : value.asDouble();
    }

    private ScoreProfileView toView(ScoreProfileRecord record) {
        return new ScoreProfileView(record.id, record.name, record.description, record.active,
                record.weights, record.mappings, record.thresholds,
                record.createTime, record.updateTime);
    }

    private ScoreProfileRecord require(long id) {
        ScoreProfileRecord record = repository.findById(id);
        if (record == null) {
            throw ApiException.notFound("评分 Profile 不存在");
        }
        return record;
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
