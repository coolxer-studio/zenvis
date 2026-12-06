package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.model.EngineModels.DecisionRecord;
import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.model.EngineModels.ResultRecord;
import com.coolxer.plugin.denoise.model.EngineModels.RuleRecord;
import com.coolxer.plugin.denoise.model.EngineModels.RunRecord;
import com.coolxer.plugin.denoise.repository.ClickHouseDenoiseRepository;
import com.coolxer.plugin.denoise.repository.ScoreProfileRepository;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DenoisePipelineTest {

    private static final String MATCH_ALL =
            "{\"logic\":\"AND\",\"conditions\":[{\"field\":\"event_uid\",\"op\":\"exists\",\"value\":true}]}";

    private ClickHouseDenoiseRepository clickHouse;
    private RuleService ruleService;
    private FingerprintService fingerprintService;
    private DenoisePipeline pipeline;
    private List<DecisionRecord> decisionStore;
    private List<ResultRecord> resultStore;
    private Map<String, RawEvent> eventIndex;
    private List<RuleRecord> staticRules;
    private List<RuleRecord> dynamicRules;

    @BeforeEach
    void setUp() {
        clickHouse = mock(ClickHouseDenoiseRepository.class);
        ruleService = mock(RuleService.class);
        fingerprintService = new FingerprintService();
        ScoreProfileRepository profileRepository = mock(ScoreProfileRepository.class);
        when(profileRepository.active()).thenReturn(null);
        RiskScoringService riskScoringService = new RiskScoringService(profileRepository);
        pipeline = new DenoisePipeline(clickHouse, ruleService, fingerprintService,
                new StaticRuleService(new ConditionEvaluator()),
                new DynamicRuleService(new ConditionEvaluator(), fingerprintService, 120),
                riskScoringService);

        decisionStore = new ArrayList<>();
        resultStore = new ArrayList<>();
        eventIndex = new LinkedHashMap<>();
        staticRules = new ArrayList<>();
        dynamicRules = new ArrayList<>();

        when(ruleService.enabled("STATIC")).thenAnswer(invocation -> staticRules);
        when(ruleService.enabled("DYNAMIC")).thenAnswer(invocation -> dynamicRules);
        when(clickHouse.decisionsForEvents(anyCollection())).thenAnswer(invocation ->
                latestByUid(invocation.getArgument(0)));
        when(clickHouse.decisionsForResults(anyCollection())).thenAnswer(invocation ->
                latestDecisionsByResults(invocation.getArgument(0)));
        when(clickHouse.resultsByIds(anyCollection())).thenAnswer(invocation ->
                latestResultsByIds(invocation.getArgument(0)));
        when(clickHouse.workerEventsByUids(anyCollection())).thenAnswer(invocation ->
                eventsByUids(invocation.getArgument(0)));
        doAnswer(invocation -> {
            decisionStore.addAll(invocation.getArgument(0));
            return null;
        }).when(clickHouse).insertDecisions(anyList());
        doAnswer(invocation -> {
            resultStore.addAll(invocation.getArgument(0));
            return null;
        }).when(clickHouse).insertResults(anyList());
    }

    @Test
    void unmatchedEventProducesSingletonResult() {
        RawEvent event = event("evt-00000001");
        index(List.of(event));

        DenoisePipeline.BatchOutcome outcome = processAndAggregate(List.of(event));

        assertEquals(1, outcome.scannedEvents());
        assertEquals(1, outcome.keptEvents());
        assertEquals(1, decisionStore.size());
        assertEquals(1, resultStore.size());
        DecisionRecord decision = decisionStore.get(0);
        ResultRecord result = resultStore.get(0);
        assertEquals(fingerprintService.resultIdForEvent(event.eventUid), decision.resultId);
        assertEquals(fingerprintService.resultIdForEvent(event.eventUid), result.resultId);
        assertEquals("EVENT", result.resultType);
        assertEquals(1, result.memberCount);
        assertNotNull(result.scoreBreakdown);
        assertTrue(result.priorityReason.contains("风险分"));
    }

    @Test
    void duplicateEventUidInOneBatchIsCountedOnce() {
        RawEvent event = event("evt-00000001");
        index(List.of(event));

        DenoisePipeline.BatchOutcome outcome = processAndAggregate(List.of(event, event));

        assertEquals(1, outcome.scannedEvents());
        assertEquals(1, outcome.keptEvents());
        assertEquals(1, decisionStore.size());
        assertEquals(1, resultStore.size());
        assertEquals(1, resultStore.get(0).memberCount);
    }

    @Test
    void nullConfidenceIsScoredWithDefaultInsteadOfFailing() {
        RawEvent event = event("evt-00000001");
        event.confidence = null;
        index(List.of(event));

        processAndAggregate(List.of(event));

        assertEquals(1, resultStore.size());
        JsonNode breakdown = JsonSupport.readTree(resultStore.get(0).scoreBreakdown);
        assertEquals(0.5, breakdown.path("confidence").path("value").asDouble(), 0.0001);
    }

    @Test
    void dynamicClusterCapsMemberIdsAndSamplesButKeepsExactCounts() {
        dynamicRules.add(dynamicRule(10, "TIME_WINDOW_GROUP", "dst_ip"));
        List<RawEvent> events = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            RawEvent event = event(String.format("evt-%08d", i));
            event.srcIp = "10." + (i / 65536) + "." + ((i / 256) % 256) + "." + (i % 256);
            event.eventTime = "2026-11-25T10:00:10Z";
            event.receivedAt = "2026-11-25T10:00:12Z";
            events.add(event);
        }
        index(events);

        DenoisePipeline.BatchOutcome outcome = processAndAggregate(events);

        assertEquals(1001, outcome.scannedEvents());
        assertEquals(1001, outcome.keptEvents());
        assertEquals(1, resultStore.size());
        ResultRecord result = resultStore.get(0);
        assertEquals(1001, result.memberCount);
        assertEquals("TIME_WINDOW_GROUP", result.resultType);
        JsonNode detail = JsonSupport.readTree(result.detailJson);
        assertEquals(1000, detail.path("member_event_uids").size());
        assertEquals(1001, detail.path("distinct_counts").path("src_ips").asInt());
        assertEquals(200, detail.path("sample_src_ips").size());
    }

    @Test
    void whitelistEventIsSuppressedAndNeverEntersDynamicStage() {
        staticRules.add(rule(1, "WHITELIST_CUSTOM", MATCH_ALL));
        dynamicRules.add(dynamicRule(10, "TIME_WINDOW_GROUP", "dst_ip"));
        RawEvent first = event("evt-00000001");
        RawEvent second = event("evt-00000002");
        index(List.of(first, second));

        DenoisePipeline.BatchOutcome outcome = pipeline.process(run(), List.of(first, second));

        assertEquals(2, outcome.scannedEvents());
        assertEquals(2, outcome.suppressedEvents());
        assertEquals(0, outcome.keptEvents());
        assertTrue(outcome.affectedResultIds().isEmpty());
        assertEquals(2, decisionStore.size());
        assertTrue(decisionStore.stream().allMatch(decision -> "SUPPRESSED".equals(decision.decision)));
        assertTrue(decisionStore.stream().allMatch(decision -> decision.resultId.isEmpty()));
        assertTrue(resultStore.isEmpty());
    }

    @Test
    void keptEventsEnterDynamicStageWithoutWritingIntermediateRows() {
        dynamicRules.add(dynamicRule(10, "TIME_WINDOW_GROUP", "dst_ip"));
        RawEvent first = event("evt-00000001");
        RawEvent second = event("evt-00000002");
        index(List.of(first, second));

        DenoisePipeline.BatchOutcome outcome = pipeline.process(run(), List.of(first, second));

        assertEquals(2, outcome.keptEvents());
        assertEquals(1, outcome.affectedResultIds().size());
        assertEquals(2, decisionStore.size());
        assertTrue(resultStore.isEmpty(), "动态结果只在运行结束统一聚合时写入");

        pipeline.aggregateResults(run(), outcome.affectedResultIds(), pipeline.context());

        assertEquals(1, resultStore.size());
        ResultRecord result = resultStore.get(0);
        assertEquals(2, result.memberCount);
        assertEquals("TIME_WINDOW_GROUP", result.resultType);
    }

    @Test
    void dynamicMergeAcrossBatchesAggregatesOnceAtRunEnd() {
        dynamicRules.add(dynamicRule(10, "TIME_WINDOW_GROUP", "dst_ip"));
        RawEvent first = event("evt-00000001");
        RawEvent second = event("evt-00000002");
        index(List.of(first, second));
        Set<String> dirty = new LinkedHashSet<>();

        dirty.addAll(pipeline.process(run(), List.of(first)).affectedResultIds());
        dirty.addAll(pipeline.process(run(), List.of(second)).affectedResultIds());
        assertEquals(1, dirty.size());
        assertTrue(resultStore.isEmpty());

        pipeline.aggregateResults(run(), dirty, pipeline.context());

        assertEquals(1, resultStore.size());
        assertEquals(2, resultStore.get(0).memberCount);
    }

    @Test
    void repeatedAggregationDoesNotDoubleCountMembers() {
        dynamicRules.add(dynamicRule(10, "TIME_WINDOW_GROUP", "dst_ip"));
        RawEvent first = event("evt-00000001");
        RawEvent second = event("evt-00000002");
        index(List.of(first, second));
        DenoisePipeline.BatchOutcome outcome = pipeline.process(run(), List.of(first, second));

        pipeline.aggregateResults(run(), outcome.affectedResultIds(), pipeline.context());
        pipeline.aggregateResults(run(), outcome.affectedResultIds(), pipeline.context());

        assertEquals(2, resultStore.size());
        assertEquals(2, resultStore.get(resultStore.size() - 1).memberCount);
    }

    @Test
    void replayReevaluatesExistingDecision() {
        RawEvent event = event("evt-00000001");
        index(List.of(event));
        DecisionRecord previous = decision("evt-00000001", "SUPPRESSED", "");
        previous.staticDecision = "WHITELIST";
        decisionStore.add(previous);

        DenoisePipeline.BatchOutcome outcome = processAndAggregate(List.of(event));

        assertEquals(1, outcome.scannedEvents());
        assertEquals(1, outcome.keptEvents());
        assertEquals(0, outcome.suppressedEvents());
        DecisionRecord latest = decisionStore.get(decisionStore.size() - 1);
        assertEquals("KEPT", latest.decision);
        assertEquals(1, resultStore.size());
    }

    @Test
    void replayTombstonesResultThatLosesItsOnlyMember() {
        RawEvent event = event("evt-00000001");
        index(List.of(event));
        DecisionRecord previous = decision("evt-00000001", "KEPT", "old-result");
        previous.dynamicRuleId = null;
        decisionStore.add(previous);
        ResultRecord old = new ResultRecord();
        old.resultId = "old-result";
        old.resultType = "EVENT";
        old.sourceId = event.sourceId;
        old.severity = event.severity;
        old.attackStage = event.attackStage;
        old.assetCriticality = event.assetCriticality;
        old.firstEventTime = event.eventTime;
        old.lastEventTime = event.eventTime;
        old.memberCount = 1;
        old.riskScore = 80;
        old.priority = "P1";
        old.scoreBreakdown = "{}";
        old.priorityReason = "old";
        old.createdAt = event.receivedAt;
        old.updatedAt = event.receivedAt;
        resultStore.add(old);
        staticRules.add(rule(1, "WHITELIST_CUSTOM", MATCH_ALL));

        DenoisePipeline.BatchOutcome outcome = processAndAggregate(List.of(event));

        assertEquals(1, outcome.suppressedEvents());
        assertTrue(outcome.affectedResultIds().contains("old-result"));
        ResultRecord tombstone = resultStore.stream()
                .filter(result -> "old-result".equals(result.resultId))
                .reduce((first, second) -> second)
                .orElseThrow();
        assertEquals(0, tombstone.memberCount);
        assertEquals("P3", tombstone.priority);
        assertTrue(tombstone.priorityReason.contains("重放"));
    }

    @Test
    void replayMovingEventToAnotherClusterTombstonesOldResult() {
        RawEvent event = event("evt-00000001");
        index(List.of(event));
        DecisionRecord previous = decision("evt-00000001", "KEPT", "old-cluster");
        previous.dynamicRuleId = 10L;
        decisionStore.add(previous);
        ResultRecord old = new ResultRecord();
        old.resultId = "old-cluster";
        old.resultType = "TIME_WINDOW_GROUP";
        old.dynamicRuleId = 10L;
        old.sourceId = event.sourceId;
        old.severity = event.severity;
        old.attackStage = event.attackStage;
        old.assetCriticality = event.assetCriticality;
        old.firstEventTime = event.eventTime;
        old.lastEventTime = event.eventTime;
        old.memberCount = 1;
        old.priority = "P2";
        old.scoreBreakdown = "{}";
        old.priorityReason = "old";
        old.createdAt = event.receivedAt;
        old.updatedAt = event.receivedAt;
        resultStore.add(old);

        DenoisePipeline.BatchOutcome outcome = processAndAggregate(List.of(event));

        assertTrue(outcome.affectedResultIds().contains("old-cluster"));
        assertTrue(outcome.affectedResultIds().contains(
                fingerprintService.resultIdForEvent(event.eventUid)));
        ResultRecord tombstone = resultStore.stream()
                .filter(result -> "old-cluster".equals(result.resultId))
                .reduce((first, second) -> second)
                .orElseThrow();
        assertEquals(0, tombstone.memberCount);
        ResultRecord singleton = resultStore.stream()
                .filter(result -> fingerprintService.resultIdForEvent(event.eventUid)
                        .equals(result.resultId))
                .reduce((first, second) -> second)
                .orElseThrow();
        assertEquals(1, singleton.memberCount);
        assertEquals("EVENT", singleton.resultType);
    }

    private DenoisePipeline.BatchOutcome processAndAggregate(List<RawEvent> events) {
        DenoisePipeline.BatchOutcome outcome = pipeline.process(run(), events);
        pipeline.aggregateResults(run(), outcome.affectedResultIds(), pipeline.context());
        return outcome;
    }

    private List<DecisionRecord> latestByUid(Collection<String> uids) {
        Map<String, DecisionRecord> latest = new LinkedHashMap<>();
        for (DecisionRecord decision : decisionStore) {
            latest.put(decision.eventUid, decision);
        }
        return uids.stream().map(latest::get).filter(Objects::nonNull).toList();
    }

    private Map<String, List<DecisionRecord>> latestDecisionsByResults(Collection<String> resultIds) {
        Map<String, DecisionRecord> latest = new LinkedHashMap<>();
        for (DecisionRecord decision : decisionStore) {
            latest.put(decision.eventUid, decision);
        }
        Map<String, List<DecisionRecord>> selected = new LinkedHashMap<>();
        for (DecisionRecord decision : latest.values()) {
            if (decision.resultId != null && resultIds.contains(decision.resultId)) {
                selected.computeIfAbsent(decision.resultId, key -> new ArrayList<>()).add(decision);
            }
        }
        return selected;
    }

    private Map<String, ResultRecord> latestResultsByIds(Collection<String> resultIds) {
        Map<String, ResultRecord> latest = new LinkedHashMap<>();
        for (ResultRecord result : resultStore) {
            latest.put(result.resultId, result);
        }
        Map<String, ResultRecord> selected = new LinkedHashMap<>();
        for (String resultId : resultIds) {
            ResultRecord result = latest.get(resultId);
            if (result != null && result.memberCount > 0) {
                selected.put(resultId, result);
            }
        }
        return selected;
    }

    private Map<String, RawEvent> eventsByUids(Collection<String> uids) {
        Map<String, RawEvent> selected = new LinkedHashMap<>();
        for (String uid : uids) {
            RawEvent event = eventIndex.get(uid);
            if (event != null) {
                selected.put(uid, event);
            }
        }
        return selected;
    }

    private void index(List<RawEvent> events) {
        events.forEach(event -> eventIndex.put(event.eventUid, event));
    }

    private RunRecord run() {
        RunRecord run = new RunRecord();
        run.runId = "run-test";
        run.mode = "AUTO";
        run.status = "RUNNING";
        return run;
    }

    private RuleRecord rule(long id, String type, String conditions) {
        RuleRecord rule = new RuleRecord();
        rule.id = id;
        rule.stage = "STATIC";
        rule.ruleType = type;
        rule.name = type + "-" + id;
        rule.conditions = conditions;
        rule.priority = (int) id;
        rule.enabled = true;
        rule.permanent = true;
        return rule;
    }

    private RuleRecord dynamicRule(long id, String type, String groupBy) {
        RuleRecord rule = new RuleRecord();
        rule.id = id;
        rule.stage = "DYNAMIC";
        rule.ruleType = type;
        rule.name = type + "-" + id;
        rule.conditions = MATCH_ALL;
        rule.priority = (int) id;
        rule.windowSeconds = 300;
        rule.groupBy = groupBy;
        rule.enabled = true;
        return rule;
    }

    private DecisionRecord decision(String eventUid, String decision, String resultId) {
        DecisionRecord record = new DecisionRecord();
        record.eventUid = eventUid;
        record.runId = "old-run";
        record.sourceId = "waf-01";
        record.eventTime = "2026-11-25T10:00:10Z";
        record.receivedAt = "2026-11-25T10:00:12Z";
        record.severity = "CRITICAL";
        record.attackStage = "IMPACT";
        record.assetCriticality = "CRITICAL";
        record.assetId = "asset-001";
        record.userName = "alice";
        record.srcIp = "203.0.113.10";
        record.dstIp = "10.24.8.15";
        record.confidence = 1.0;
        record.decision = decision;
        record.staticDecision = "NONE";
        record.resultId = resultId;
        record.updatedAt = "2026-11-25T10:00:13Z";
        return record;
    }

    private RawEvent event(String uid) {
        RawEvent event = new RawEvent();
        event.eventUid = uid;
        event.schemaVersion = "1.0";
        event.sourceId = "waf-01";
        event.sourceName = "边界 WAF";
        event.product = "WAF";
        event.vendor = "Example";
        event.logType = "waf";
        event.eventId = "1001";
        event.eventTime = "2026-11-25T10:00:10Z";
        event.receivedAt = "2026-11-25T10:00:12Z";
        event.severity = "CRITICAL";
        event.category = "intrusion";
        event.ruleId = "1001";
        event.ruleName = "SQL 注入";
        event.attackStage = "IMPACT";
        event.srcIp = "203.0.113.10";
        event.srcPort = 45123;
        event.dstIp = "10.24.8.15";
        event.dstPort = 443;
        event.userName = "alice";
        event.hostName = "web-01";
        event.assetId = "asset-001";
        event.assetCriticality = "CRITICAL";
        event.action = "block";
        event.outcome = "blocked";
        event.handlingStatus = "OPEN";
        event.confidence = 1.0;
        event.message = "SQL injection detected";
        event.rawPayload = "raw";
        event.labels = "{}";
        event.ext = "{}";
        return event;
    }
}
