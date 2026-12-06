package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.api.PageData;
import com.coolxer.plugin.denoise.model.ApiModels.RunDetail;
import com.coolxer.plugin.denoise.model.ApiModels.RunView;
import com.coolxer.plugin.denoise.model.EngineModels.RunRecord;
import com.coolxer.plugin.denoise.repository.RuntimeRepository;
import com.coolxer.plugin.denoise.util.TimeSupport;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class RunService {

    private final RuntimeRepository repository;

    public RunService(RuntimeRepository repository) {
        this.repository = repository;
    }

    public PageData<RunView> list(String fromText, String toText, String status, String mode,
                                  int page, int perPage) {
        Instant to = fromText == null && toText == null ? Instant.now()
                : (toText == null || toText.isBlank() ? Instant.now()
                : TimeSupport.requireInstant(toText, "to"));
        Instant from = fromText == null || fromText.isBlank() ? to.minus(Duration.ofHours(24))
                : TimeSupport.requireInstant(fromText, "from");
        if (from.isAfter(to)) {
            throw ApiException.badRequest("from 不能晚于 to");
        }
        if (TimeSupport.exceeds(from, to, Duration.ofDays(31))) {
            throw ApiException.badRequest("运行记录查询时间范围不能超过 31 天");
        }
        int safePage = Math.max(1, page);
        int safePerPage = Math.min(Math.max(1, perPage), 200);
        long total = repository.countRuns(from, to, status, mode);
        List<RunView> rows = repository.listRuns(from, to, status, mode,
                        safePerPage, (safePage - 1) * safePerPage)
                .stream().map(this::toView).toList();
        return new PageData<>(rows, total, safePage, safePerPage);
    }

    public RunDetail detail(String runId) {
        RunRecord record = repository.findRun(runId);
        if (record == null) {
            throw ApiException.notFound("运行记录不存在或已超过 180 天保留期");
        }
        return toDetail(record);
    }

    public RunView toView(RunRecord record) {
        return new RunView(record.runId, record.mode, record.status, record.startedAt,
                record.finishedAt, record.rangeFrom, record.rangeTo, record.scheduledFor,
                record.scannedEvents, record.suppressedEvents,
                record.keptEvents, record.mergedClusters, record.mergedEvents,
                record.errorMessage, record.operator);
    }

    public RunDetail toDetail(RunRecord record) {
        return new RunDetail(record.runId, record.mode, record.status, record.startedAt,
                record.finishedAt, durationSeconds(record.startedAt, record.finishedAt),
                record.scannedEvents, record.suppressedEvents, record.keptEvents,
                record.mergedClusters, record.mergedEvents, record.errorMessage, record.operator,
                record.rangeFrom, record.rangeTo, record.scheduledFor,
                record.createdAt);
    }

    private Long durationSeconds(String startedAt, String finishedAt) {
        Instant start = TimeSupport.parse(startedAt);
        Instant finish = TimeSupport.parse(finishedAt);
        if (start == null || finish == null) {
            return null;
        }
        return Math.max(0L, Duration.between(start, finish).getSeconds());
    }
}
