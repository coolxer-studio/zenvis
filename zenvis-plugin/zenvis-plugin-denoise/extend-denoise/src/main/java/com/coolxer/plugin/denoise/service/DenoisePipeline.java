package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.model.EngineModels.DecisionRecord;
import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.model.EngineModels.ResultRecord;
import com.coolxer.plugin.denoise.model.EngineModels.RuleRecord;
import com.coolxer.plugin.denoise.model.EngineModels.RunRecord;
import com.coolxer.plugin.denoise.model.EngineModels.ScoreProfileRecord;
import com.coolxer.plugin.denoise.repository.ClickHouseDenoiseRepository;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.coolxer.plugin.denoise.util.TimeSupport;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class DenoisePipeline {

    private static final int MEMBER_ID_LIMIT = 1000;
    private static final int SAMPLE_LIMIT = 200;
    private static final Map<String, Integer> SEVERITY_RANK = Map.of(
            "CRITICAL", 6, "HIGH", 5, "MEDIUM", 4, "LOW", 3, "INFO", 2, "UNKNOWN", 1);
    private static final Map<String, Integer> ASSET_RANK = Map.of(
            "CRITICAL", 5, "HIGH", 4, "MEDIUM", 3, "LOW", 2, "UNKNOWN", 1);
    private static final Map<String, Integer> STAGE_RANK = Map.ofEntries(
            Map.entry("IMPACT", 14), Map.entry("EXFILTRATION", 13),
            Map.entry("CREDENTIAL_ACCESS", 12), Map.entry("INITIAL_ACCESS", 11),
            Map.entry("COMMAND_AND_CONTROL", 10), Map.entry("LATERAL_MOVEMENT", 9),
            Map.entry("PRIVILEGE_ESCALATION", 8), Map.entry("EXECUTION", 7),
            Map.entry("PERSISTENCE", 6), Map.entry("DEFENSE_EVASION", 5),
            Map.entry("COLLECTION", 4), Map.entry("DISCOVERY", 3),
            Map.entry("RECON", 2), Map.entry("UNKNOWN", 1));

    private final ClickHouseDenoiseRepository clickHouse;
    private final RuleService ruleService;
    private final FingerprintService fingerprintService;
    private final StaticRuleService staticRuleService;
    private final DynamicRuleService dynamicRuleService;
    private final RiskScoringService riskScoringService;

    public DenoisePipeline(ClickHouseDenoiseRepository clickHouse, RuleService ruleService,
                           FingerprintService fingerprintService, StaticRuleService staticRuleService,
                           DynamicRuleService dynamicRuleService,
                           RiskScoringService riskScoringService) {
        this.clickHouse = clickHouse;
        this.ruleService = ruleService;
        this.fingerprintService = fingerprintService;
        this.staticRuleService = staticRuleService;
        this.dynamicRuleService = dynamicRuleService;
        this.riskScoringService = riskScoringService;
    }

    public BatchOutcome process(RunRecord run, List<RawEvent> events) {
        return process(run, events, context());
    }

    public PipelineContext context() {
        return new PipelineContext(ruleService.enabled("STATIC"), ruleService.enabled("DYNAMIC"),
                riskScoringService.active());
    }

    /**
     * 单遍处理一批事件：批内先去重，再完成静态判断和动态归簇，最后一次性写入决策。
     * 未命中白名单的事件直接留在内存中进入动态阶段，不经过中间交接表。
     */
    public BatchOutcome process(RunRecord run, List<RawEvent> events, PipelineContext context) {
        if (events == null || events.isEmpty()) {
            return new BatchOutcome(0, 0, 0, Set.of());
        }
        Map<String, RawEvent> uniqueById = new LinkedHashMap<>();
        for (RawEvent event : events) {
            if (event.eventUid == null || event.eventUid.isBlank()) {
                throw new IllegalStateException("原始事件缺少 event_uid，拒绝处理该批次");
            }
            uniqueById.put(event.eventUid, event);
        }
        events = new ArrayList<>(uniqueById.values());
        List<String> eventUids = events.stream().map(event -> event.eventUid).toList();
        Map<String, DecisionRecord> existing = new HashMap<>();
        clickHouse.decisionsForEvents(eventUids)
                .forEach(decision -> existing.put(decision.eventUid, decision));

        List<DecisionRecord> decisions = new ArrayList<>(events.size());
        Set<String> affectedResults = new LinkedHashSet<>();
        long scanned = 0;
        long suppressed = 0;
        long kept = 0;
        Instant now = Instant.now();

        for (RawEvent event : events) {
            scanned++;
            DecisionRecord previous = existing.get(event.eventUid);
            if (previous != null && previous.resultId != null && !previous.resultId.isBlank()) {
                affectedResults.add(previous.resultId);
            }

            String fingerprint = fingerprintService.fingerprint(event);
            StaticRuleService.StaticOutcome staticOutcome =
                    staticRuleService.evaluate(event, fingerprint, context.staticRules());
            DecisionRecord decision = new DecisionRecord();
            decision.eventUid = event.eventUid;
            decision.runId = run.runId;
            decision.sourceId = event.sourceId;
            decision.eventTime = event.eventTime;
            decision.receivedAt = event.receivedAt;
            decision.handlingStatus = event.handlingStatus;
            decision.fingerprint = fingerprint;
            decision.staticDecision = staticOutcome.staticDecision();
            decision.staticRuleId = staticOutcome.staticRuleId();
            decision.suppressReason = staticOutcome.suppressReason();
            decision.assetId = event.assetId;
            decision.userName = event.userName;
            decision.srcIp = event.srcIp;
            decision.dstIp = event.dstIp;
            decision.severity = event.severity;
            decision.attackStage = event.attackStage;
            decision.assetCriticality = event.assetCriticality;
            decision.confidence = event.confidence;
            decision.updatedAt = TimeSupport.rfc3339(now);

            if ("SUPPRESSED".equals(staticOutcome.decision())) {
                decision.decision = "SUPPRESSED";
                decision.clusterId = "";
                decision.resultId = "";
                decision.dynamicRuleId = null;
                decision.lateEvent = false;
                suppressed++;
            } else {
                DynamicRuleService.DynamicOutcome dynamic =
                        dynamicRuleService.evaluate(event, fingerprint, context.dynamicRules());
                decision.decision = "KEPT";
                decision.dynamicRuleId = dynamic.ruleId();
                decision.clusterId = dynamic.clusterId() == null ? "" : dynamic.clusterId();
                decision.resultId = dynamic.resultId();
                decision.lateEvent = dynamic.lateEvent();
                kept++;
                affectedResults.add(decision.resultId);
            }
            decisions.add(decision);
        }

        clickHouse.insertDecisions(decisions);
        return new BatchOutcome(scanned, suppressed, kept, affectedResults);
    }

    /**
     * 在运行结束（或脏结果达到上限）时统一聚合受影响的 result_id。
     *
     * <p>决策表 FINAL 是唯一事实来源，因此分片聚合不会重复累计结果；同一结果只在
     * 本方法中按当前全部成员重算一次并覆盖写入。</p>
     */
    public void aggregateResults(RunRecord run, Collection<String> resultIds,
                                 PipelineContext context) {
        if (resultIds == null || resultIds.isEmpty()) {
            return;
        }
        List<String> ids = new ArrayList<>(new LinkedHashSet<>(resultIds));
        Map<Long, RuleRecord> ruleById = new HashMap<>();
        context.staticRules().forEach(rule -> ruleById.put(rule.id, rule));
        context.dynamicRules().forEach(rule -> ruleById.put(rule.id, rule));

        Map<String, ResultRecord> existingResults = clickHouse.resultsByIds(ids);
        Map<String, List<DecisionRecord>> memberDecisions = clickHouse.decisionsForResults(ids);
        Set<String> representativeUids = new LinkedHashSet<>();
        for (String resultId : ids) {
            String representativeUid = pickRepresentative(
                    memberDecisions.getOrDefault(resultId, List.of()));
            if (representativeUid != null) {
                representativeUids.add(representativeUid);
            }
        }
        Map<String, RawEvent> knownEvents = clickHouse.workerEventsByUids(representativeUids);

        Instant now = Instant.now();
        List<ResultRecord> results = new ArrayList<>();
        for (String resultId : ids) {
            List<DecisionRecord> decisions = memberDecisions.getOrDefault(resultId, List.of());
            ResultRecord result = aggregateDecisions(resultId, decisions, existingResults,
                    knownEvents, ruleById, context.scoreProfile());
            if (result == null) {
                ResultRecord previousResult = existingResults.get(resultId);
                if (previousResult != null) {
                    results.add(tombstone(previousResult, now));
                }
                continue;
            }
            results.add(result);
        }
        clickHouse.insertResults(results);
    }

    private ResultRecord aggregateDecisions(String resultId, List<DecisionRecord> decisions,
                                            Map<String, ResultRecord> existingResults,
                                            Map<String, RawEvent> knownEvents,
                                            Map<Long, RuleRecord> ruleById,
                                            ScoreProfileRecord scoreProfile) {
        if (decisions.isEmpty()) {
            return null;
        }
        ResultRecord existing = existingResults.get(resultId);
        Instant now = Instant.now();
        Instant first = null;
        Instant last = null;
        String representativeUid = pickRepresentative(decisions);
        String maxSeverity = "UNKNOWN";
        String maxAsset = "UNKNOWN";
        String maxStage = "UNKNOWN";
        int maxSeverityRank = 0;
        int maxAssetRank = 0;
        int maxStageRank = 0;
        Double maxConfidence = null;
        boolean lateEvent = false;
        String clusterId = "";
        Long dynamicRuleId = null;
        List<String> memberUids = new ArrayList<>();
        Set<String> assets = new LinkedHashSet<>();
        Set<String> users = new LinkedHashSet<>();
        Set<String> srcIps = new LinkedHashSet<>();
        Set<String> dstIps = new LinkedHashSet<>();

        for (DecisionRecord decision : decisions) {
            Instant eventTime = TimeSupport.parse(decision.eventTime);
            if (eventTime != null) {
                if (first == null || eventTime.isBefore(first)) {
                    first = eventTime;
                }
                if (last == null || eventTime.isAfter(last)) {
                    last = eventTime;
                }
            }
            if (memberUids.size() < MEMBER_ID_LIMIT) {
                memberUids.add(decision.eventUid);
            }
            add(assets, decision.assetId);
            add(users, decision.userName);
            add(srcIps, decision.srcIp);
            add(dstIps, decision.dstIp);
            if (decision.clusterId != null && !decision.clusterId.isBlank() && clusterId.isEmpty()) {
                clusterId = decision.clusterId;
            }
            if (dynamicRuleId == null && decision.dynamicRuleId != null) {
                dynamicRuleId = decision.dynamicRuleId;
            }
            lateEvent = lateEvent || decision.lateEvent;
            if (decision.confidence != null) {
                maxConfidence = maxConfidence == null
                        ? decision.confidence
                        : Math.max(maxConfidence, decision.confidence);
            }

            int severityRank = rank(SEVERITY_RANK, decision.severity);
            if (severityRank > maxSeverityRank) {
                maxSeverityRank = severityRank;
                maxSeverity = normalizeRank(SEVERITY_RANK, decision.severity);
            }
            int assetRank = rank(ASSET_RANK, decision.assetCriticality);
            if (assetRank > maxAssetRank) {
                maxAssetRank = assetRank;
                maxAsset = normalizeRank(ASSET_RANK, decision.assetCriticality);
            }
            int stageRank = rank(STAGE_RANK, decision.attackStage);
            if (stageRank > maxStageRank) {
                maxStageRank = stageRank;
                maxStage = normalizeRank(STAGE_RANK, decision.attackStage);
            }
        }

        RawEvent representative = representativeUid == null ? null : knownEvents.get(representativeUid);
        if (representative == null && representativeUid != null) {
            representative = clickHouse.workerEventsByUids(List.of(representativeUid))
                    .get(representativeUid);
        }
        if (representative != null) {
            maxSeverity = higher(maxSeverity, representative.severity, SEVERITY_RANK);
            maxAsset = higher(maxAsset, representative.assetCriticality, ASSET_RANK);
            maxStage = higher(maxStage, representative.attackStage, STAGE_RANK);
            if (representative.confidence != null && (maxConfidence == null
                    || representative.confidence > maxConfidence)) {
                maxConfidence = representative.confidence;
            }
        }

        RiskScoringService.ScoreOutcome score = riskScoringService.score(scoreProfile,
                maxSeverity, maxConfidence, maxAsset, maxStage, decisions.size(),
                assets.size(), users.size(), srcIps.size(), dstIps.size());
        ResultRecord result = new ResultRecord();
        result.resultId = resultId;
        result.resultType = resultType(dynamicRuleId, existing, ruleById);
        result.clusterId = clusterId;
        result.dynamicRuleId = dynamicRuleId;
        result.representativeEventUid = representativeUid == null ? "" : representativeUid;
        result.sourceId = representative == null ? decisions.get(0).sourceId : representative.sourceId;
        result.sourceName = representative == null ? "" : representative.sourceName;
        result.product = representative == null ? "" : representative.product;
        result.vendor = representative == null ? "" : representative.vendor;
        result.logType = representative == null ? "" : representative.logType;
        result.eventId = representative == null ? "" : representative.eventId;
        result.ruleId = representative == null ? "" : representative.ruleId;
        result.ruleName = representative == null ? "" : representative.ruleName;
        result.category = representative == null ? "" : representative.category;
        result.severity = maxSeverity;
        result.attackStage = maxStage;
        result.srcIp = representative == null ? "" : representative.srcIp;
        result.dstIp = representative == null ? "" : representative.dstIp;
        result.userName = representative == null ? "" : representative.userName;
        result.hostName = representative == null ? "" : representative.hostName;
        result.assetId = representative == null ? "" : representative.assetId;
        result.assetCriticality = maxAsset;
        result.message = representative == null ? "" : representative.message;
        result.firstEventTime = TimeSupport.rfc3339(first == null ? now : first);
        result.lastEventTime = TimeSupport.rfc3339(last == null ? now : last);
        result.memberCount = decisions.size();
        result.riskScore = score.riskScore();
        result.priority = score.priority();
        result.scoreBreakdown = score.scoreBreakdown();
        result.priorityReason = score.priorityReason();
        result.lateEvent = lateEvent;
        result.createdAt = existing == null ? TimeSupport.rfc3339(now) : existing.createdAt;
        result.updatedAt = TimeSupport.rfc3339(now);
        result.memberEventUids = memberUids;

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("member_event_uids", memberUids);
        detail.put("member_event_uids_truncated", decisions.size() > MEMBER_ID_LIMIT);
        detail.put("member_id_limit", MEMBER_ID_LIMIT);
        detail.put("sample_limit", SAMPLE_LIMIT);
        detail.put("distinct_counts", Map.of(
                "assets", assets.size(),
                "users", users.size(),
                "src_ips", srcIps.size(),
                "dst_ips", dstIps.size()));
        detail.put("sample_assets", sample(assets));
        detail.put("sample_users", sample(users));
        detail.put("sample_src_ips", sample(srcIps));
        detail.put("sample_dst_ips", sample(dstIps));
        result.detailJson = JsonSupport.write(detail);
        return result;
    }

    private String pickRepresentative(List<DecisionRecord> decisions) {
        Instant representativeTime = null;
        String representativeUid = null;
        int representativeRank = -1;
        for (DecisionRecord decision : decisions) {
            Instant eventTime = TimeSupport.parse(decision.eventTime);
            Instant eventInstant = eventTime == null ? Instant.EPOCH : eventTime;
            int severityRank = rank(SEVERITY_RANK, decision.severity);
            boolean better = severityRank > representativeRank
                    || (severityRank == representativeRank && (representativeTime == null
                    || eventInstant.isBefore(representativeTime)));
            if (better) {
                representativeRank = severityRank;
                representativeTime = eventInstant;
                representativeUid = decision.eventUid;
            }
        }
        return representativeUid;
    }

    private String resultType(Long dynamicRuleId, ResultRecord existing, Map<Long, RuleRecord> ruleById) {
        if (dynamicRuleId == null) {
            return "EVENT";
        }
        RuleRecord rule = ruleById.get(dynamicRuleId);
        if (rule != null) {
            return rule.ruleType;
        }
        return existing == null ? "TIME_WINDOW_GROUP" : existing.resultType;
    }

    private void add(Set<String> values, String value) {
        if (value != null && !value.isBlank()) {
            values.add(value.trim());
        }
    }

    private List<String> sample(Set<String> values) {
        return values.stream().sorted(Comparator.naturalOrder()).limit(SAMPLE_LIMIT).toList();
    }

    private int rank(Map<String, Integer> ranks, String value) {
        String normalized = value == null ? "UNKNOWN" : value.trim().toUpperCase(Locale.ROOT);
        return ranks.getOrDefault(normalized, 1);
    }

    private String normalizeRank(Map<String, Integer> ranks, String value) {
        String normalized = value == null ? "UNKNOWN" : value.trim().toUpperCase(Locale.ROOT);
        return ranks.containsKey(normalized) ? normalized : "UNKNOWN";
    }

    private ResultRecord tombstone(ResultRecord existing, Instant now) {
        ResultRecord result = new ResultRecord();
        result.resultId = existing.resultId;
        result.resultType = existing.resultType;
        result.clusterId = existing.clusterId;
        result.dynamicRuleId = existing.dynamicRuleId;
        result.representativeEventUid = "";
        result.sourceId = existing.sourceId;
        result.sourceName = existing.sourceName;
        result.product = existing.product;
        result.vendor = existing.vendor;
        result.logType = existing.logType;
        result.eventId = existing.eventId;
        result.ruleId = existing.ruleId;
        result.ruleName = existing.ruleName;
        result.category = existing.category;
        result.severity = existing.severity;
        result.attackStage = existing.attackStage;
        result.srcIp = "";
        result.dstIp = "";
        result.userName = "";
        result.hostName = "";
        result.assetId = "";
        result.assetCriticality = existing.assetCriticality;
        result.message = "";
        result.firstEventTime = existing.firstEventTime;
        result.lastEventTime = existing.lastEventTime;
        result.memberCount = 0;
        result.riskScore = 0;
        result.priority = "P3";
        result.scoreBreakdown = "{}";
        result.priorityReason = "重放后该结果已无剩余成员";
        result.lateEvent = false;
        result.detailJson = "{\"deleted\":true}";
        result.createdAt = existing.createdAt;
        result.updatedAt = TimeSupport.rfc3339(now);
        return result;
    }

    private String higher(String left, String right, Map<String, Integer> ranks) {
        return rank(ranks, right) > rank(ranks, left) ? normalizeRank(ranks, right) : left;
    }

    public record BatchOutcome(long scannedEvents, long suppressedEvents, long keptEvents,
                               Set<String> affectedResultIds) {
    }

    public record PipelineContext(List<RuleRecord> staticRules, List<RuleRecord> dynamicRules,
                                  ScoreProfileRecord scoreProfile) {
    }
}
