package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.api.PageData;
import com.coolxer.plugin.denoise.model.ApiModels.DecisionView;
import com.coolxer.plugin.denoise.model.ApiModels.EventDetail;
import com.coolxer.plugin.denoise.model.ApiModels.HealthStatus;
import com.coolxer.plugin.denoise.model.ApiModels.OverviewStats;
import com.coolxer.plugin.denoise.model.ApiModels.PriorityPoint;
import com.coolxer.plugin.denoise.model.ApiModels.RawEventView;
import com.coolxer.plugin.denoise.model.ApiModels.ResultDetail;
import com.coolxer.plugin.denoise.model.ApiModels.ResultView;
import com.coolxer.plugin.denoise.model.ApiModels.SourcePoint;
import com.coolxer.plugin.denoise.model.ApiModels.TrendPoint;
import com.coolxer.plugin.denoise.model.EngineModels.DecisionRecord;
import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.model.EngineModels.ResultRecord;
import com.coolxer.plugin.denoise.model.EngineModels.RunRecord;
import com.coolxer.plugin.denoise.repository.ClickHouseDenoiseRepository;
import com.coolxer.plugin.denoise.repository.RuntimeRepository;
import com.coolxer.plugin.denoise.util.TimeSupport;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

@Service
public class QueryService {

    private final ClickHouseDenoiseRepository clickHouse;
    private final RuntimeRepository runtimeRepository;

    public QueryService(ClickHouseDenoiseRepository clickHouse, RuntimeRepository runtimeRepository) {
        this.clickHouse = clickHouse;
        this.runtimeRepository = runtimeRepository;
    }

    public PageData<RawEventView> events(String fromText, String toText, String sourceId,
                                         String severity, String handlingStatus, String keyword,
                                         int page, int perPage) {
        TimeRange range = range(fromText, toText, 7, "原始事件", Duration.ofDays(7));
        return clickHouse.searchEvents(range.from(), range.to(), blank(sourceId), blank(severity),
                blank(handlingStatus), keyword(keyword), true, page(page), perPage(perPage));
    }

    public EventDetail event(String eventUid) {
        String uid = required(eventUid, "event_uid", 128);
        RawEvent event = clickHouse.findEvent(uid);
        if (event == null) {
            throw ApiException.notFound("原始事件不存在或已超过 90 天保留期");
        }
        List<DecisionRecord> decisions = clickHouse.decisionsForEvents(List.of(uid));
        ResultRecord result = null;
        DecisionRecord decision = decisions.isEmpty() ? null : decisions.get(0);
        if (decision != null && decision.resultId != null && !decision.resultId.isBlank()) {
            result = clickHouse.findResult(decision.resultId);
        }
        return new EventDetail(clickHouse.toView(event),
                decision == null ? null : clickHouse.toView(decision),
                result == null ? null : clickHouse.toView(result));
    }

    public PageData<DecisionView> suppressions(String fromText, String toText, String sourceId,
                                               String staticDecision, Long staticRuleId, String keyword,
                                               int page, int perPage) {
        TimeRange range = range(fromText, toText, 31, "静态命中审计");
        return clickHouse.searchSuppressions(range.from(), range.to(), blank(sourceId),
                blank(staticDecision), staticRuleId, keyword(keyword), page(page), perPage(perPage));
    }

    public PageData<ResultView> results(String fromText, String toText, String priority,
                                        String resultType, String sourceId, String keyword,
                                        int page, int perPage) {
        TimeRange range = range(fromText, toText, 31, "结果", Duration.ofDays(7));
        boolean includeMessage = !TimeSupport.exceeds(range.from(), range.to(), Duration.ofDays(7));
        return clickHouse.searchResults(range.from(), range.to(), blank(priority), blank(resultType),
                blank(sourceId), keyword(keyword), includeMessage, page(page), perPage(perPage));
    }

    public ResultDetail resultDetail(String resultId, int eventLimit) {
        String id = required(resultId, "result_id", 128);
        ResultRecord result = clickHouse.findResult(id);
        if (result == null) {
            throw ApiException.notFound("降噪结果不存在或已超过 180 天保留期");
        }
        int limit = Math.min(Math.max(1, eventLimit), 1000);
        List<DecisionRecord> decisions = clickHouse.decisionsForResult(id);
        List<DecisionRecord> limitedDecisions = decisions.stream().limit(limit).toList();
        List<String> uids = limitedDecisions.stream()
                .map(decision -> decision.eventUid).toList();
        List<RawEvent> events = clickHouse.eventsByUids(uids).values().stream()
                .sorted(Comparator.comparing(event -> event.eventTime == null ? "" : event.eventTime))
                .toList();
        return new ResultDetail(clickHouse.toView(result),
                events.stream().map(clickHouse::toView).toList(),
                limitedDecisions.stream().map(clickHouse::toView).toList());
    }

    public List<RawEventView> resultEvents(String resultId, int eventLimit) {
        return resultDetail(resultId, eventLimit).events();
    }

    public OverviewStats overview(String fromText, String toText) {
        TimeRange range = range(fromText, toText, 31, "统计");
        ClickHouseDenoiseRepository.OverviewCounts counts =
                clickHouse.overviewCounts(range.from(), range.to());
        RunRecord latest = runtimeRepository.latestRun();
        long considered = counts.suppressedEvents() + counts.keptEvents();
        double suppressRate = considered == 0 ? 0.0
                : Math.round(counts.suppressedEvents() * 10000.0 / considered) / 10000.0;
        return new OverviewStats(counts.rawEvents(), counts.receivedEvents(),
                counts.suppressedEvents(), counts.keptEvents(), counts.mergedEvents(),
                counts.clusterResults(), counts.p0Results(), counts.p1Results(), suppressRate,
                latest == null ? null : latest.status,
                latest == null ? null : latest.startedAt);
    }

    public List<TrendPoint> trend(String fromText, String toText) {
        TimeRange range = range(fromText, toText, 31, "趋势");
        return clickHouse.trend(range.from(), range.to());
    }

    public List<PriorityPoint> priorityDistribution(String fromText, String toText) {
        TimeRange range = range(fromText, toText, 31, "优先级分布");
        return clickHouse.priorityDistribution(range.from(), range.to());
    }

    public List<SourcePoint> sources(String fromText, String toText, int limit) {
        TimeRange range = range(fromText, toText, 31, "数据源统计");
        return clickHouse.sourceDistribution(range.from(), range.to(),
                Math.min(Math.max(1, limit), 200));
    }

    public HealthStatus health() {
        boolean mysqlOk = runtimeRepository.ping();
        RuntimeRepository.LeaseInfo lease = new RuntimeRepository.LeaseInfo(null, null);
        RunRecord latest = null;
        if (mysqlOk) {
            try {
                lease = runtimeRepository.lease();
                latest = runtimeRepository.latestRun();
            } catch (RuntimeException ignored) {
                mysqlOk = false;
            }
        }
        return new HealthStatus(mysqlOk, clickHouse.ping(),
                lease.owner(), lease.expiresAt(),
                latest == null ? null : latest.status,
                latest == null ? null : latest.startedAt);
    }

    private TimeRange range(String fromText, String toText, int maxDays, String label) {
        return range(fromText, toText, maxDays, label, Duration.ofHours(24));
    }

    private TimeRange range(String fromText, String toText, int maxDays, String label,
                            Duration defaultSpan) {
        Instant to = blank(toText) == null ? Instant.now() : TimeSupport.requireInstant(toText, "to");
        Instant from = blank(fromText) == null ? to.minus(defaultSpan)
                : TimeSupport.requireInstant(fromText, "from");
        if (from.isAfter(to)) {
            throw ApiException.badRequest("from 不能晚于 to");
        }
        if (TimeSupport.exceeds(from, to, Duration.ofDays(maxDays))) {
            throw ApiException.badRequest(label + "查询时间范围不能超过 " + maxDays + " 天");
        }
        return new TimeRange(from, to);
    }

    private int page(int page) {
        return Math.max(1, page);
    }

    private int perPage(int perPage) {
        return Math.min(Math.max(1, perPage), 200);
    }

    private String keyword(String value) {
        String keyword = blank(value);
        if (keyword != null && keyword.length() > 100) {
            throw ApiException.badRequest("keyword 不能超过 100 个字符");
        }
        return keyword;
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

    private String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private record TimeRange(Instant from, Instant to) {
    }
}
