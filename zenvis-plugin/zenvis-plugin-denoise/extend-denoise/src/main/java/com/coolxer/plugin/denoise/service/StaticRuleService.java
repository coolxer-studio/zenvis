package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.model.EngineModels.RuleRecord;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class StaticRuleService {

    private static final Set<String> HANDLED_STATUSES =
            Set.of("HANDLED", "CLOSED", "FALSE_POSITIVE", "IGNORED");

    private final ConditionEvaluator evaluator;

    public StaticRuleService(ConditionEvaluator evaluator) {
        this.evaluator = evaluator;
    }

    public StaticOutcome evaluate(RawEvent event, String fingerprint,
                                  List<RuleRecord> rules) {
        for (RuleRecord rule : rules) {
            if (WhitelistRuleCompiler.isWhitelist(rule.ruleType)
                    && matches(rule, event, fingerprint)) {
                return new StaticOutcome("SUPPRESSED", "WHITELIST", rule.id,
                        "命中白名单规则 #" + rule.id + " " + rule.name,
                        "命中白名单规则 #" + rule.id);
            }
        }
        String status = event.handlingStatus == null ? "UNKNOWN"
                : event.handlingStatus.trim().toUpperCase(Locale.ROOT);
        if (HANDLED_STATUSES.contains(status)) {
            return new StaticOutcome("SUPPRESSED", "UPSTREAM_HANDLED", null,
                    "上游处置状态为 " + status,
                    "上游已处理状态 " + status + " 参与静态抑制");
        }
        return new StaticOutcome("KEPT", "NONE", null, null, null);
    }

    private boolean matches(RuleRecord rule, RawEvent event, String fingerprint) {
        return evaluator.match(rule.conditions, event,
                Map.of("fingerprint", fingerprint == null ? "" : fingerprint));
    }

    public record StaticOutcome(String decision, String staticDecision, Long staticRuleId,
                                String suppressReason, String reasonDetail) {
    }
}
