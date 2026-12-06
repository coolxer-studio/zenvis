package com.coolxer.plugin.denoise.model;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import java.util.List;
import java.util.Map;

public final class ApiModels {

    private ApiModels() {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RuleView(
            long id,
            String stage,
            String ruleType,
            String name,
            String description,
            String conditions,
            Map<String, Object> ruleConfig,
            int priority,
            Integer windowSeconds,
            String groupBy,
            boolean enabled,
            Boolean permanent,
            String expiresAt,
            String revokedAt,
            String status,
            String createTime,
            String updateTime) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RuleUpsert(
            String stage,
            String ruleType,
            String name,
            String description,
            String conditions,
            Map<String, Object> ruleConfig,
            String matchField,
            List<String> values,
            String direction,
            String operator,
            String matchMode,
            Boolean ignoreCase,
            Integer priority,
            Integer windowSeconds,
            String groupBy,
            Boolean enabled,
            String sourceId,
            Integer ttlSeconds,
            Boolean permanent) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RuleTestRequest(String conditions, Map<String, Object> event) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RuleTestResult(boolean matched, String reason, long elapsedMicros) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RuleCompileRequest(String ruleType, Map<String, Object> ruleConfig,
                                     String conditions, String matchField, List<String> values,
                                     String direction, String operator, String matchMode,
                                     Boolean ignoreCase, String sourceId) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RuleCompileResult(String ruleType, String conditions,
                                    Map<String, Object> ruleConfig, String summary) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RuleValidateRequest(String conditions) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RuleReorderRequest(Integer priority) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ScoreProfileView(
            long id,
            String name,
            String description,
            boolean active,
            String weights,
            String mappings,
            String thresholds,
            String createTime,
            String updateTime) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ScoreProfileUpsert(
            String name,
            String description,
            String weights,
            String mappings,
            String thresholds,
            Boolean active) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RuleMarkProcessedRequest(
            String eventUid,
            String scope,
            Integer ttlSeconds,
            Boolean permanent,
            String reason) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RunView(
            String runId,
            String mode,
            String status,
            String startedAt,
            String finishedAt,
            String rangeFrom,
            String rangeTo,
            String scheduledFor,
            long scannedEvents,
            long suppressedEvents,
            long keptEvents,
            long mergedClusters,
            long mergedEvents,
            String errorMessage,
            String operator) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RunDetail(
            String runId,
            String mode,
            String status,
            String startedAt,
            String finishedAt,
            Long durationSeconds,
            long scannedEvents,
            long suppressedEvents,
            long keptEvents,
            long mergedClusters,
            long mergedEvents,
            String errorMessage,
            String operator,
            String rangeFrom,
            String rangeTo,
            String scheduledFor,
            String createdAt) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RunRequest(String mode, String fromTime, String toTime) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ScheduleView(
            boolean enabled,
            String cronExpression,
            String timezone,
            int startOffsetDays,
            int startOffsetHours,
            int endOffsetDays,
            int endOffsetHours,
            String nextRunAt,
            String nextRangeFrom,
            String nextRangeTo,
            String suggestedManualFrom,
            String suggestedManualTo,
            String latestScheduledAt,
            String latestRunId,
            String latestRunStatus,
            String updateTime) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ScheduleUpsert(
            Boolean enabled,
            String cronExpression,
            Integer startOffsetDays,
            Integer startOffsetHours,
            Integer endOffsetDays,
            Integer endOffsetHours) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RawEventView(
            String eventUid,
            String sourceId,
            String sourceName,
            String product,
            String vendor,
            String logType,
            String eventId,
            String eventTime,
            String receivedAt,
            String severity,
            String category,
            String ruleId,
            String ruleName,
            String attackStage,
            String srcIp,
            Integer srcPort,
            String dstIp,
            Integer dstPort,
            String userName,
            String hostName,
            String assetId,
            String assetCriticality,
            String action,
            String outcome,
            String handlingStatus,
            Double confidence,
            String message,
            String rawPayload,
            String eventJson) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record DecisionView(
            String eventUid,
            String decision,
            String staticDecision,
            String suppressReason,
            Long staticRuleId,
            Long dynamicRuleId,
            String clusterId,
            String resultId,
            boolean lateEvent,
            String runId,
            String updatedAt) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ResultView(
            String resultId,
            String resultType,
            String clusterId,
            Long dynamicRuleId,
            String representativeEventUid,
            String sourceId,
            String sourceName,
            String product,
            String vendor,
            String logType,
            String eventId,
            String ruleId,
            String ruleName,
            String category,
            String severity,
            String attackStage,
            String srcIp,
            String dstIp,
            String userName,
            String hostName,
            String assetId,
            String assetCriticality,
            String message,
            String firstEventTime,
            String lastEventTime,
            long memberCount,
            int riskScore,
            String priority,
            String scoreBreakdown,
            String priorityReason,
            boolean lateEvent,
            String detailJson,
            String updatedAt) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record OverviewStats(
            long rawEvents,
            long receivedEvents,
            long suppressedEvents,
            long keptEvents,
            long mergedEvents,
            long clusterResults,
            long p0Results,
            long p1Results,
            double suppressRate,
            String lastRunStatus,
            String lastRunAt) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record TrendPoint(String bucket, long rawEvents, long suppressedEvents, long keptEvents) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record PriorityPoint(String priority, long amount) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record SourcePoint(String sourceId, String sourceName, long amount) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record HealthStatus(
            boolean mysqlOk,
            boolean clickhouseOk,
            String leaseOwner,
            String leaseExpiresAt,
            String lastRunStatus,
            String lastRunAt) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AuthStatus(boolean canWrite, String authMode) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ResultDetail(ResultView result, List<RawEventView> events, List<DecisionView> decisions) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record EventDetail(RawEventView event, DecisionView decision, ResultView result) {
    }
}
