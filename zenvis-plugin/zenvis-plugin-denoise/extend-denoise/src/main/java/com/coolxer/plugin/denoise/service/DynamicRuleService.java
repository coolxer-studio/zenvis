package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.model.EngineModels.RuleRecord;
import com.coolxer.plugin.denoise.util.TimeSupport;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class DynamicRuleService {

    private final ConditionEvaluator evaluator;
    private final FingerprintService fingerprintService;
    private final int lateToleranceSeconds;

    public DynamicRuleService(ConditionEvaluator evaluator, FingerprintService fingerprintService,
                              @Value("${DENOISE_LATE_TOLERANCE_SECONDS:120}") int lateToleranceSeconds) {
        this.evaluator = evaluator;
        this.fingerprintService = fingerprintService;
        this.lateToleranceSeconds = Math.max(0, lateToleranceSeconds);
    }

    public DynamicOutcome evaluate(RawEvent event, String fingerprint, List<RuleRecord> rules) {
        for (RuleRecord rule : rules) {
            if (!matches(rule, event, fingerprint)) {
                continue;
            }
            int windowSeconds = rule.windowSeconds == null ? 300 : rule.windowSeconds;
            Instant eventInstant = eventInstant(event);
            Instant windowStart = TimeSupport.floor(eventInstant, windowSeconds);
            String groupKey;
            if ("EXACT_DUPLICATE".equals(rule.ruleType)) {
                groupKey = fingerprint;
            } else {
                groupKey = fingerprintService.groupKey(rule.groupBy, event);
            }
            String clusterId = fingerprintService.clusterId(rule.ruleType, rule.id, windowStart, groupKey);
            Instant received = TimeSupport.parse(event.receivedAt);
            boolean late = received != null
                    && received.isAfter(windowStart.plusSeconds(windowSeconds + lateToleranceSeconds));
            return new DynamicOutcome(rule.id, rule.ruleType, clusterId, clusterId, late);
        }
        return new DynamicOutcome(null, "EVENT", null,
                fingerprintService.resultIdForEvent(event.eventUid), false);
    }

    private boolean matches(RuleRecord rule, RawEvent event, String fingerprint) {
        return evaluator.match(rule.conditions, event,
                Map.of("fingerprint", fingerprint == null ? "" : fingerprint));
    }

    private Instant eventInstant(RawEvent event) {
        Instant instant = TimeSupport.parse(event.eventTime);
        if (instant != null) {
            return instant;
        }
        Instant received = TimeSupport.parse(event.receivedAt);
        return received == null ? Instant.now() : received;
    }

    public record DynamicOutcome(Long ruleId, String ruleType, String clusterId,
                                 String resultId, boolean lateEvent) {
    }
}
