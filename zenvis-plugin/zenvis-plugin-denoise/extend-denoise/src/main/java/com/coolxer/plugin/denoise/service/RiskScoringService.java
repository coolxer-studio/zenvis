package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.model.EngineModels.ScoreProfileRecord;
import com.coolxer.plugin.denoise.repository.ScoreProfileRepository;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

@Service
public class RiskScoringService {

    private static final double[] DEFAULT_WEIGHTS = {30, 20, 15, 15, 10, 10};
    private static final Map<String, Double> DEFAULT_SEVERITY = Map.of(
            "CRITICAL", 30.0, "HIGH", 24.0, "MEDIUM", 15.0, "LOW", 6.0,
            "INFO", 0.0, "UNKNOWN", 8.0);
    private static final Map<String, Double> DEFAULT_ASSET = Map.of(
            "CRITICAL", 15.0, "HIGH", 12.0, "MEDIUM", 8.0, "LOW", 3.0, "UNKNOWN", 5.0);
    private static final Map<String, Double> DEFAULT_STAGE = Map.ofEntries(
            Map.entry("INITIAL_ACCESS", 15.0), Map.entry("CREDENTIAL_ACCESS", 15.0),
            Map.entry("EXFILTRATION", 15.0), Map.entry("IMPACT", 15.0),
            Map.entry("EXECUTION", 14.0), Map.entry("PRIVILEGE_ESCALATION", 14.0),
            Map.entry("LATERAL_MOVEMENT", 14.0), Map.entry("COMMAND_AND_CONTROL", 14.0),
            Map.entry("PERSISTENCE", 13.0), Map.entry("DEFENSE_EVASION", 10.0),
            Map.entry("COLLECTION", 10.0), Map.entry("DISCOVERY", 8.0),
            Map.entry("RECON", 5.0), Map.entry("UNKNOWN", 3.0));

    private final ScoreProfileRepository profileRepository;

    public RiskScoringService(ScoreProfileRepository profileRepository) {
        this.profileRepository = profileRepository;
    }

    public ScoreOutcome score(String severity, Double confidence, String assetCriticality,
                              String attackStage, long memberCount, long distinctAssets,
                              long distinctUsers, long distinctSrcIps, long distinctDstIps) {
        return score(profileRepository.active(), severity, confidence, assetCriticality,
                attackStage, memberCount, distinctAssets, distinctUsers, distinctSrcIps,
                distinctDstIps);
    }

    public ScoreProfileRecord active() {
        return profileRepository.active();
    }

    public ScoreOutcome score(ScoreProfileRecord profile, String severity, Double confidence,
                              String assetCriticality, String attackStage, long memberCount,
                              long distinctAssets, long distinctUsers, long distinctSrcIps,
                              long distinctDstIps) {
        Weights weights = weights(profile);
        Mappings mappings = mappings(profile);
        Thresholds thresholds = thresholds(profile);

        String severityKey = normalize(severity, mappings.severity());
        String assetKey = normalize(assetCriticality, mappings.asset());
        String stageKey = normalize(attackStage, mappings.stage());
        double confidenceValue = clamp(confidence == null ? mappings.confidenceDefault() : confidence, 0, 1);
        long breadth = Math.max(Math.max(distinctAssets, distinctUsers),
                Math.max(distinctSrcIps, distinctDstIps));

        double severityRaw = mapped(mappings.severity(), severityKey);
        double assetRaw = mapped(mappings.asset(), assetKey);
        double stageRaw = mapped(mappings.stage(), stageKey);
        double frequencyRaw = bucket(mappings.frequency(), memberCount);
        double breadthRaw = bucket(mappings.breadth(), breadth);

        double severityScore = scale(severityRaw, weights.severity(), 30);
        double confidenceScore = weights.confidence() * confidenceValue;
        double assetScore = scale(assetRaw, weights.assetCriticality(), 15);
        double stageScore = scale(stageRaw, weights.attackStage(), 15);
        double frequencyScore = scale(frequencyRaw, weights.frequency(), 10);
        double breadthScore = scale(breadthRaw, weights.breadth(), 10);
        double total = severityScore + confidenceScore + assetScore + stageScore
                + frequencyScore + breadthScore;
        int riskScore = (int) Math.round(clamp(total, 0, 100));

        String priority;
        String reason;
        if (riskScore >= thresholds.p0()) {
            priority = "P0";
            reason = "风险分 " + riskScore + " ≥ P0 阈值 " + fmt(thresholds.p0());
        } else if (riskScore >= thresholds.p1()) {
            priority = "P1";
            reason = "风险分 " + riskScore + " 命中 P1 阈值 " + fmt(thresholds.p1())
                    + "–" + fmt(thresholds.p0() - 1);
        } else if (riskScore >= thresholds.p2()) {
            priority = "P2";
            reason = "风险分 " + riskScore + " 命中 P2 阈值 " + fmt(thresholds.p2())
                    + "–" + fmt(thresholds.p1() - 1);
        } else {
            priority = "P3";
            reason = "风险分 " + riskScore + " 低于 P2 阈值 " + fmt(thresholds.p2());
        }

        Map<String, Object> breakdown = new LinkedHashMap<>();
        breakdown.put("severity", detail(severityKey, severityRaw, severityScore));
        breakdown.put("confidence", detail(confidenceValue, weights.confidence() * confidenceValue, confidenceScore));
        breakdown.put("asset_criticality", detail(assetKey, assetRaw, assetScore));
        breakdown.put("attack_stage", detail(stageKey, stageRaw, stageScore));
        breakdown.put("frequency", detail(memberCount, frequencyRaw, frequencyScore));
        breakdown.put("breadth", detail(breadth, breadthRaw, breadthScore));
        breakdown.put("total", riskScore);
        breakdown.put("weights", Map.of(
                "severity", weights.severity(),
                "confidence", weights.confidence(),
                "asset_criticality", weights.assetCriticality(),
                "attack_stage", weights.attackStage(),
                "frequency", weights.frequency(),
                "breadth", weights.breadth()));
        return new ScoreOutcome(riskScore, priority, JsonSupport.write(breakdown), reason);
    }

    private Map<String, Object> detail(Object value, double raw, double score) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("value", value);
        detail.put("raw", round(raw));
        detail.put("score", round(score));
        return detail;
    }

    private double scale(double raw, double configuredWeight, double defaultWeight) {
        return raw * (configuredWeight / defaultWeight);
    }

    private Weights weights(ScoreProfileRecord profile) {
        JsonNode node = json(profile == null ? null : profile.weights,
                "{\"severity\":30,\"confidence\":20,\"asset_criticality\":15,\"attack_stage\":15,"
                        + "\"frequency\":10,\"breadth\":10}");
        return new Weights(
                node.path("severity").asDouble(DEFAULT_WEIGHTS[0]),
                node.path("confidence").asDouble(DEFAULT_WEIGHTS[1]),
                node.path("asset_criticality").asDouble(DEFAULT_WEIGHTS[2]),
                node.path("attack_stage").asDouble(DEFAULT_WEIGHTS[3]),
                node.path("frequency").asDouble(DEFAULT_WEIGHTS[4]),
                node.path("breadth").asDouble(DEFAULT_WEIGHTS[5]));
    }

    private Mappings mappings(ScoreProfileRecord profile) {
        JsonNode node = json(profile == null ? null : profile.mappings, ScoreProfileService.DEFAULT_MAPPINGS);
        return new Mappings(
                node.path("confidence_default").asDouble(0.5),
                map(node.path("severity"), DEFAULT_SEVERITY),
                map(node.path("asset_criticality"), DEFAULT_ASSET),
                map(node.path("attack_stage"), DEFAULT_STAGE),
                buckets(node.path("frequency")),
                buckets(node.path("breadth")));
    }

    private Thresholds thresholds(ScoreProfileRecord profile) {
        JsonNode node = json(profile == null ? null : profile.thresholds,
                ScoreProfileService.DEFAULT_THRESHOLDS);
        return new Thresholds(node.path("p0").asDouble(85),
                node.path("p1").asDouble(70), node.path("p2").asDouble(50));
    }

    private JsonNode json(String value, String fallback) {
        try {
            return JsonSupport.mapper().readTree(value == null || value.isBlank() ? fallback : value);
        } catch (Exception exception) {
            return JsonSupport.mapper().createObjectNode();
        }
    }

    private Map<String, Double> map(JsonNode node, Map<String, Double> fallback) {
        Map<String, Double> result = new LinkedHashMap<>(fallback);
        if (node != null && node.isObject()) {
            node.fields().forEachRemaining(entry -> {
                if (entry.getValue().isNumber()) {
                    result.put(entry.getKey().toUpperCase(Locale.ROOT), entry.getValue().asDouble());
                }
            });
        }
        return result;
    }

    private Map<Long, Double> buckets(JsonNode node) {
        Map<Long, Double> result = new TreeMap<>();
        if (node != null && node.isArray()) {
            for (JsonNode bucket : node) {
                if (bucket.has("min") && bucket.has("score")) {
                    result.put(bucket.path("min").asLong(), bucket.path("score").asDouble());
                }
            }
        }
        if (result.isEmpty()) {
            result.put(1L, 0.0);
            result.put(2L, 3.0);
            result.put(5L, 6.0);
            result.put(20L, 8.0);
            result.put(100L, 10.0);
        }
        return result;
    }

    private double bucket(Map<Long, Double> buckets, long value) {
        double score = 0;
        for (Map.Entry<Long, Double> entry : buckets.entrySet()) {
            if (value >= entry.getKey()) {
                score = entry.getValue();
            }
        }
        return score;
    }

    private double mapped(Map<String, Double> mapping, String key) {
        return mapping.getOrDefault(key, mapping.getOrDefault("UNKNOWN", 0.0));
    }

    private String normalize(String value, Map<String, Double> mapping) {
        String normalized = value == null ? "UNKNOWN" : value.trim().toUpperCase(Locale.ROOT);
        return mapping.containsKey(normalized) ? normalized : "UNKNOWN";
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private String fmt(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    public record ScoreOutcome(int riskScore, String priority, String scoreBreakdown, String priorityReason) {
    }

    private record Weights(double severity, double confidence, double assetCriticality,
                           double attackStage, double frequency, double breadth) {
    }

    private record Mappings(double confidenceDefault, Map<String, Double> severity,
                            Map<String, Double> asset, Map<String, Double> stage,
                            Map<Long, Double> frequency, Map<Long, Double> breadth) {
    }

    private record Thresholds(double p0, double p1, double p2) {
    }
}
