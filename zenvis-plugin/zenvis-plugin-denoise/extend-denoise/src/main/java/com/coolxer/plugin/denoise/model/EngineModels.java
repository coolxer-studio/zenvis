package com.coolxer.plugin.denoise.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class EngineModels {

    private EngineModels() {
    }

    public static final class RawEvent {
        public String eventUid;
        public String schemaVersion = "1.0";
        public String sourceId;
        public String sourceName;
        public String product;
        public String vendor;
        public String logType;
        public String eventId;
        public String eventTime;
        public String receivedAt;
        public String severity = "UNKNOWN";
        public String category;
        public String ruleId;
        public String ruleName;
        public String attackStage = "UNKNOWN";
        public String srcIp;
        public Integer srcPort;
        public String dstIp;
        public Integer dstPort;
        public String userName;
        public String hostName;
        public String assetId;
        public String assetCriticality = "UNKNOWN";
        public String action;
        public String outcome;
        public String handlingStatus = "UNKNOWN";
        public Double confidence;
        public String message;
        public String rawPayload;
        public String labels;
        public String ext;
        public String insertTime;
        public String zenvisId;

        public String text(String field) {
            return switch (field) {
                case "event_uid" -> eventUid;
                case "source_id" -> sourceId;
                case "source_name" -> sourceName;
                case "product" -> product;
                case "vendor" -> vendor;
                case "log_type" -> logType;
                case "event_id" -> eventId;
                case "event_time" -> eventTime;
                case "received_at" -> receivedAt;
                case "severity" -> severity;
                case "category" -> category;
                case "rule_id" -> ruleId;
                case "rule_name" -> ruleName;
                case "attack_stage" -> attackStage;
                case "src_ip" -> srcIp;
                case "dst_ip" -> dstIp;
                case "user_name" -> userName;
                case "host_name" -> hostName;
                case "asset_id" -> assetId;
                case "asset_criticality" -> assetCriticality;
                case "action" -> action;
                case "outcome" -> outcome;
                case "handling_status" -> handlingStatus;
                case "message" -> message;
                default -> "";
            };
        }

        public Object value(String field) {
            return switch (field) {
                case "src_port" -> srcPort;
                case "dst_port" -> dstPort;
                case "confidence" -> confidence;
                case "event_time" -> eventTime;
                default -> text(field);
            };
        }
    }

    public static final class RuleRecord {
        public long id;
        public String stage;
        public String ruleType;
        public String name;
        public String description;
        public String conditions;
        public String ruleConfig;
        public int priority = 100;
        public Integer windowSeconds = 300;
        public String groupBy;
        public boolean enabled = true;
        public boolean permanent = true;
        public String expiresAt;
        public String revokedAt;
        public String createTime;
        public String updateTime;
    }

    public static final class ScoreProfileRecord {
        public long id;
        public String name;
        public String description;
        public boolean active;
        public String weights;
        public String mappings;
        public String thresholds;
        public String createTime;
        public String updateTime;
    }

    public static final class DecisionRecord {
        public String eventUid;
        public String runId;
        public String sourceId;
        public String eventTime;
        public String receivedAt;
        public String handlingStatus;
        public String fingerprint;
        public String staticDecision;
        public Long staticRuleId;
        public Long dynamicRuleId;
        public String clusterId;
        public String resultId;
        public String decision;
        public String suppressReason;
        public boolean lateEvent;
        public String updatedAt;
        public String assetId;
        public String userName;
        public String srcIp;
        public String dstIp;
        public String severity;
        public String attackStage;
        public String assetCriticality;
        public Double confidence;
    }

    public static final class ResultRecord {
        public String resultId;
        public String resultType;
        public String clusterId;
        public Long dynamicRuleId;
        public String representativeEventUid;
        public String sourceId;
        public String sourceName;
        public String product;
        public String vendor;
        public String logType;
        public String eventId;
        public String ruleId;
        public String ruleName;
        public String category;
        public String severity;
        public String attackStage;
        public String srcIp;
        public String dstIp;
        public String userName;
        public String hostName;
        public String assetId;
        public String assetCriticality;
        public String message;
        public String firstEventTime;
        public String lastEventTime;
        public long memberCount;
        public String priority = "P3";
        public int riskScore;
        public String scoreBreakdown;
        public String priorityReason;
        public boolean lateEvent;
        public String detailJson;
        public String updatedAt;
        public String createdAt;

        public List<String> memberEventUids = new ArrayList<>();
        public Set<String> distinctAssets = new LinkedHashSet<>();
        public Set<String> distinctUsers = new LinkedHashSet<>();
        public Set<String> distinctSrcIps = new LinkedHashSet<>();
        public Set<String> distinctDstIps = new LinkedHashSet<>();
        public Map<String, Object> detail = new LinkedHashMap<>();
    }

    public static final class RunRecord {
        public String runId;
        public String mode;
        public String scheduledFor;
        public String status;
        public String rangeFrom;
        public String rangeTo;
        public String startedAt;
        public String finishedAt;
        public long scannedEvents;
        public long suppressedEvents;
        public long keptEvents;
        public long mergedClusters;
        public long mergedEvents;
        public String errorMessage;
        public String operator;
        public String createdAt;
    }

    public static final class ScheduleRecord {
        public boolean enabled;
        public String cronExpression;
        public int startOffsetDays;
        public int startOffsetHours;
        public int endOffsetDays;
        public int endOffsetHours;
        public String updatedBy;
        public String createTime;
        public String updateTime;
    }

    public static final class Cursor {
        public String insertTime;
        public String zenvisId;

        public Cursor(String insertTime, String zenvisId) {
            this.insertTime = insertTime;
            this.zenvisId = zenvisId;
        }
    }
}
