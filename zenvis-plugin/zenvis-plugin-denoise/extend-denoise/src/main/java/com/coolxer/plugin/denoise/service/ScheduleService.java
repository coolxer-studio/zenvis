package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.model.ApiModels.ScheduleUpsert;
import com.coolxer.plugin.denoise.model.ApiModels.ScheduleView;
import com.coolxer.plugin.denoise.model.EngineModels.RunRecord;
import com.coolxer.plugin.denoise.model.EngineModels.ScheduleRecord;
import com.coolxer.plugin.denoise.repository.RuntimeRepository;
import com.coolxer.plugin.denoise.repository.ScheduleRepository;
import com.coolxer.plugin.denoise.util.TimeSupport;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Service
public class ScheduleService {

    public static final String TIMEZONE = "Asia/Shanghai";
    private static final ZoneId ZONE = ZoneId.of(TIMEZONE);
    private static final int MAX_LOOKBACK_DAYS = 36_500;

    private final ScheduleRepository scheduleRepository;
    private final RuntimeRepository runtimeRepository;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public ScheduleService(ScheduleRepository scheduleRepository,
                           RuntimeRepository runtimeRepository,
                           AuditService auditService,
                           @Qualifier("pluginMysqlTransactionManager")
                           PlatformTransactionManager transactionManager) {
        this.scheduleRepository = scheduleRepository;
        this.runtimeRepository = runtimeRepository;
        this.auditService = auditService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public ScheduleRecord current() {
        ScheduleRecord record = scheduleRepository.find();
        if (record == null) {
            throw ApiException.unavailable("定时任务配置不存在，请先执行插件数据库迁移");
        }
        return record;
    }

    public ScheduleView view() {
        ScheduleRecord record = current();
        Instant now = Instant.now();
        Instant next = nextOccurrence(record, now);
        Instant latest = latestDueOccurrence(record, now);
        Window nextWindow = next == null ? null : window(record, next);
        Window latestWindow = latest == null ? null : window(record, latest);
        RunRecord latestRun = runtimeRepository.latestScheduledRun();
        return new ScheduleView(record.enabled, record.cronExpression, TIMEZONE,
                record.startOffsetDays, record.startOffsetHours,
                record.endOffsetDays, record.endOffsetHours,
                TimeSupport.rfc3339(next),
                nextWindow == null ? null : TimeSupport.rfc3339(nextWindow.from()),
                nextWindow == null ? null : TimeSupport.rfc3339(nextWindow.to()),
                latestWindow == null ? null : TimeSupport.rfc3339(latestWindow.from()),
                latestWindow == null ? null : TimeSupport.rfc3339(latestWindow.to()),
                latestRun == null ? null : latestRun.scheduledFor,
                latestRun == null ? null : latestRun.runId,
                latestRun == null ? null : latestRun.status,
                record.updateTime);
    }

    public ScheduleView update(ScheduleUpsert request, AuthService.Operator operator) {
        ScheduleRecord beforeRecord = current();
        ScheduleRecord updated = validate(request, beforeRecord);
        AuthService.Operator actual = operator == null ? AuthService.Operator.system() : operator;
        return transactionTemplate.execute(status -> {
            scheduleRepository.update(updated, actual.id());
            ScheduleView after = view();
            auditService.record(actual, "SCHEDULE_UPDATE", "SCHEDULE", "1",
                    toAuditView(beforeRecord), after, null);
            return after;
        });
    }

    public Instant nextOccurrence(ScheduleRecord record, Instant after) {
        CronExpression cron = cron(record.cronExpression);
        LocalDateTime next = cron.next(LocalDateTime.ofInstant(after, ZONE));
        return next == null ? null : next.atZone(ZONE).toInstant();
    }

    public Instant latestDueOccurrence(ScheduleRecord record, Instant now) {
        CronExpression cron = cron(record.cronExpression);
        LocalDateTime nowLocal = LocalDateTime.ofInstant(now, ZONE);
        long lookbackDays = 1;
        while (lookbackDays <= MAX_LOOKBACK_DAYS) {
            LocalDateTime start = nowLocal.minusDays(lookbackDays);
            LocalDateTime first = cron.next(start);
            if (first == null) {
                return null;
            }
            if (!first.isAfter(nowLocal)) {
                LocalDateTime latest = first;
                while (true) {
                    LocalDateTime next = cron.next(latest);
                    if (next == null || next.isAfter(nowLocal)) {
                        break;
                    }
                    latest = next;
                }
                return latest.atZone(ZONE).toInstant();
            }
            lookbackDays *= 2;
        }
        return null;
    }

    public Window window(ScheduleRecord record, Instant occurrence) {
        Instant from = occurrence.minus(offset(record.startOffsetDays, record.startOffsetHours));
        Instant to = occurrence.minus(offset(record.endOffsetDays, record.endOffsetHours));
        if (!from.isBefore(to)) {
            throw ApiException.badRequest("开始偏移必须大于结束偏移");
        }
        return new Window(from, to);
    }

    private ScheduleRecord validate(ScheduleUpsert request, ScheduleRecord current) {
        if (request == null) {
            throw ApiException.badRequest("请求体不能为空");
        }
        ScheduleRecord record = new ScheduleRecord();
        record.enabled = request.enabled() == null ? current.enabled : request.enabled();
        record.cronExpression = request.cronExpression() == null || request.cronExpression().isBlank()
                ? current.cronExpression : request.cronExpression().trim();
        if (record.cronExpression.length() > 128) {
            throw ApiException.badRequest("cron_expression 不能超过 128 个字符");
        }
        cron(record.cronExpression);
        if (nextOccurrence(record, Instant.now()) == null) {
            throw ApiException.badRequest("cron_expression 没有可执行的下一次时间");
        }
        record.startOffsetDays = offsetValue(request.startOffsetDays(), current.startOffsetDays,
                "start_offset_days");
        record.startOffsetHours = hourValue(request.startOffsetHours(), current.startOffsetHours,
                "start_offset_hours");
        record.endOffsetDays = offsetValue(request.endOffsetDays(), current.endOffsetDays,
                "end_offset_days");
        record.endOffsetHours = hourValue(request.endOffsetHours(), current.endOffsetHours,
                "end_offset_hours");
        if (offsetHours(record.startOffsetDays, record.startOffsetHours)
                <= offsetHours(record.endOffsetDays, record.endOffsetHours)) {
            throw ApiException.badRequest("开始偏移必须大于结束偏移");
        }
        return record;
    }

    private CronExpression cron(String expression) {
        if (expression == null || expression.isBlank()) {
            throw ApiException.badRequest("cron_expression 不能为空");
        }
        String[] fields = expression.trim().split("\\s+");
        if (fields.length != 5) {
            throw ApiException.badRequest("cron_expression 必须是 5 段表达式：分 时 日 月 周");
        }
        try {
            return CronExpression.parse("0 " + String.join(" ", fields));
        } catch (IllegalArgumentException exception) {
            throw ApiException.badRequest("cron_expression 不合法：" + exception.getMessage());
        }
    }

    private int offsetValue(Integer value, int fallback, String field) {
        int actual = value == null ? fallback : value;
        if (actual < 0) {
            throw ApiException.badRequest(field + " 必须大于等于 0");
        }
        return actual;
    }

    private int hourValue(Integer value, int fallback, String field) {
        int actual = offsetValue(value, fallback, field);
        if (actual > 23) {
            throw ApiException.badRequest(field + " 必须在 0–23 之间");
        }
        return actual;
    }

    private long offsetHours(int days, int hours) {
        return (long) days * 24L + hours;
    }

    private Duration offset(int days, int hours) {
        return Duration.ofHours(offsetHours(days, hours));
    }

    private ScheduleView toAuditView(ScheduleRecord record) {
        return new ScheduleView(record.enabled, record.cronExpression, TIMEZONE,
                record.startOffsetDays, record.startOffsetHours,
                record.endOffsetDays, record.endOffsetHours,
                null, null, null, null, null, null, null, null, record.updateTime);
    }

    public record Window(Instant from, Instant to) {
    }
}
