package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.model.ApiModels.RunRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RunView;
import com.coolxer.plugin.denoise.model.EngineModels.Cursor;
import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.model.EngineModels.RunRecord;
import com.coolxer.plugin.denoise.model.EngineModels.ScheduleRecord;
import com.coolxer.plugin.denoise.repository.AuditRepository;
import com.coolxer.plugin.denoise.repository.ClickHouseDenoiseRepository;
import com.coolxer.plugin.denoise.repository.RuntimeRepository;
import com.coolxer.plugin.denoise.util.TimeSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class DenoiseWorker implements InitializingBean, DisposableBean {

    private static final Logger LOG = LoggerFactory.getLogger(DenoiseWorker.class);

    private final RuntimeRepository runtimeRepository;
    private final ClickHouseDenoiseRepository clickHouse;
    private final DenoisePipeline pipeline;
    private final AuditRepository auditRepository;
    private final AuditService auditService;
    private final RunService runService;
    private final ScheduleService scheduleService;
    private final int initialDelaySeconds;
    private final int intervalSeconds;
    private final int batchSize;
    private final int leaseSeconds;
    private final int heartbeatSeconds;
    private final int retentionDays;
    private final int maxDirtyResults;
    private final int scanLateDays;

    private final String workerId = "denoise-" + UUID.randomUUID();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicLong lastCleanup = new AtomicLong(0);
    private volatile boolean stopping;
    private ScheduledExecutorService scheduler;
    private ScheduledExecutorService heartbeat;

    public DenoiseWorker(RuntimeRepository runtimeRepository, ClickHouseDenoiseRepository clickHouse,
                         DenoisePipeline pipeline, AuditRepository auditRepository,
                         AuditService auditService, RunService runService,
                         ScheduleService scheduleService,
                         @Value("${DENOISE_WORKER_INITIAL_DELAY_SECONDS:30}") int initialDelaySeconds,
                         @Value("${DENOISE_WORKER_INTERVAL_SECONDS:30}") int intervalSeconds,
                         @Value("${DENOISE_WORKER_BATCH_SIZE:20000}") int batchSize,
                         @Value("${DENOISE_WORKER_LEASE_SECONDS:120}") int leaseSeconds,
                         @Value("${DENOISE_WORKER_HEARTBEAT_SECONDS:30}") int heartbeatSeconds,
                         @Value("${DENOISE_RETENTION_DAYS:180}") int retentionDays,
                         @Value("${DENOISE_MAX_DIRTY_RESULTS:200000}") int maxDirtyResults,
                         @Value("${DENOISE_SCAN_LATE_DAYS:7}") int scanLateDays) {
        this.runtimeRepository = runtimeRepository;
        this.clickHouse = clickHouse;
        this.pipeline = pipeline;
        this.auditRepository = auditRepository;
        this.auditService = auditService;
        this.runService = runService;
        this.scheduleService = scheduleService;
        this.initialDelaySeconds = Math.max(0, initialDelaySeconds);
        this.intervalSeconds = Math.max(5, intervalSeconds);
        this.batchSize = Math.min(Math.max(1, batchSize), 20000);
        this.leaseSeconds = Math.max(30, leaseSeconds);
        this.heartbeatSeconds = Math.max(5, heartbeatSeconds);
        this.retentionDays = Math.max(1, retentionDays);
        this.maxDirtyResults = Math.min(Math.max(1, maxDirtyResults), 1_000_000);
        this.scanLateDays = Math.min(Math.max(0, scanLateDays), 90);
    }

    @Override
    public void afterPropertiesSet() {
        scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "denoise-worker");
            thread.setDaemon(true);
            return thread;
        });
        heartbeat = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "denoise-lease-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.scheduleWithFixedDelay(this::scheduledTick,
                initialDelaySeconds, intervalSeconds, TimeUnit.SECONDS);
    }

    public RunView triggerManual(RunRequest request, AuthService.Operator operator) {
        if (stopping) {
            throw ApiException.unavailable("Worker 正在停止，不能触发运行");
        }
        if (!running.compareAndSet(false, true)) {
            throw ApiException.conflict("已有降噪运行正在进行");
        }
        boolean leaseAcquired = false;
        boolean submitted = false;
        try {
            String mode = request == null || request.mode() == null || request.mode().isBlank()
                    ? "MANUAL" : request.mode().trim().toUpperCase(Locale.ROOT);
            if (!"MANUAL".equals(mode)) {
                throw ApiException.badRequest("手动触发只支持 mode=MANUAL，定时任务由调度配置自动触发");
            }
            if (request.fromTime() == null || request.fromTime().isBlank()
                    || request.toTime() == null || request.toTime().isBlank()) {
                throw ApiException.badRequest("手动触发必须提供 from_time 和 to_time");
            }
            Instant from = TimeSupport.requireInstant(request.fromTime(), "from_time");
            Instant to = TimeSupport.requireInstant(request.toTime(), "to_time");
            if (!from.isBefore(to)) {
                throw ApiException.badRequest("from_time 必须早于 to_time");
            }
            if (to.isAfter(Instant.now())) {
                throw ApiException.badRequest("to_time 不能晚于当前时间");
            }
            if (!runtimeRepository.tryAcquireLease(workerId, leaseSeconds)) {
                throw ApiException.conflict("已有降噪运行正在进行");
            }
            leaseAcquired = true;
            RunRecord run = new RunRecord();
            run.runId = "run-" + UUID.randomUUID().toString().replace("-", "");
            run.mode = mode;
            run.status = "RUNNING";
            run.operator = operator == null ? "system" : operator.name() + "(" + operator.id() + ")";
            runtimeRepository.createRun(run, from, to, null);
            RunRecord persisted = runtimeRepository.findRun(run.runId);
            RunView view = runService.toView(persisted == null ? run : persisted);
            try {
                auditService.record(operator, "RUN_TRIGGER", "RUN", run.runId, null, view,
                        "mode=" + mode);
            } catch (RuntimeException auditFailure) {
                try {
                    runtimeRepository.finishRun(run, "FAILED", "触发运行审计失败");
                } catch (RuntimeException ignored) {
                }
                throw auditFailure;
            }
            try {
                scheduler.submit(() -> {
                    try {
                        execute(run, from, to);
                    } finally {
                        running.set(false);
                        submitScheduledTick();
                    }
                });
                submitted = true;
            } catch (RejectedExecutionException exception) {
                try {
                    runtimeRepository.finishRun(run, "FAILED", "Worker 调度器不可用");
                } catch (RuntimeException ignored) {
                }
                throw ApiException.unavailable("Worker 调度器不可用");
            }
            return view;
        } catch (RuntimeException exception) {
            if (!submitted && leaseAcquired) {
                try {
                    runtimeRepository.releaseLease(workerId);
                } catch (RuntimeException ignored) {
                }
            }
            if (!submitted) {
                running.set(false);
            }
            throw exception;
        }
    }

    private void scheduledTick() {
        if (stopping || !running.compareAndSet(false, true)) {
            return;
        }
        boolean leaseAcquired = false;
        boolean executed = false;
        try {
            if (otherInstanceHoldsLease()) {
                return;
            }
            ScheduleRecord config = scheduleService.current();
            if (!config.enabled) {
                return;
            }
            Instant due = scheduleService.latestDueOccurrence(config, Instant.now());
            if (due == null || runtimeRepository.findScheduledRun(due) != null) {
                return;
            }
            if (!runtimeRepository.tryAcquireLease(workerId, leaseSeconds)) {
                return;
            }
            leaseAcquired = true;
            runtimeRepository.markStaleRunningInterrupted(Instant.now().minusSeconds(leaseSeconds));

            config = scheduleService.current();
            if (!config.enabled) {
                return;
            }
            due = scheduleService.latestDueOccurrence(config, Instant.now());
            if (due == null || runtimeRepository.findScheduledRun(due) != null) {
                return;
            }
            ScheduleService.Window window = scheduleService.window(config, due);
            RunRecord run = new RunRecord();
            run.runId = "run-" + UUID.randomUUID().toString().replace("-", "");
            run.mode = "AUTO";
            run.scheduledFor = TimeSupport.rfc3339(due);
            run.status = "RUNNING";
            run.operator = "system";
            runtimeRepository.createRun(run, window.from(), window.to(), due);
            executed = true;
            execute(run, window.from(), window.to());
            leaseAcquired = false;
        } catch (ApiException exception) {
            LOG.warn("定时降噪任务触发失败: {}", exception.getMessage());
        } catch (RuntimeException exception) {
            LOG.error("定时降噪任务触发异常", exception);
        } finally {
            if (leaseAcquired) {
                try {
                    runtimeRepository.releaseLease(workerId);
                } catch (RuntimeException ignored) {
                }
            }
            running.set(false);
            if (executed) {
                submitScheduledTick();
            }
        }
    }

    private void submitScheduledTick() {
        if (stopping || scheduler == null || scheduler.isShutdown()) {
            return;
        }
        try {
            scheduler.submit(this::scheduledTick);
        } catch (RejectedExecutionException ignored) {
        }
    }

    private boolean otherInstanceHoldsLease() {
        RuntimeRepository.LeaseInfo lease = runtimeRepository.lease();
        if (lease == null || lease.owner() == null || lease.owner().isBlank()
                || workerId.equals(lease.owner()) || lease.expiresAt() == null) {
            return false;
        }
        Instant expiresAt = TimeSupport.parse(lease.expiresAt());
        return expiresAt != null && expiresAt.isAfter(Instant.now());
    }

    private void execute(RunRecord run, Instant from, Instant to) {
        ScheduledFuture<?> heartbeatTask = null;
        try {
            if (!runtimeRepository.tryAcquireLease(workerId, leaseSeconds)) {
                runtimeRepository.finishRun(run, "SKIPPED", "其他实例持有 Worker lease");
                return;
            }
            runtimeRepository.markStaleRunningInterrupted(Instant.now().minusSeconds(leaseSeconds));
            heartbeatTask = heartbeat.scheduleAtFixedRate(() ->
                            runtimeRepository.renewLease(workerId, leaseSeconds),
                    heartbeatSeconds, heartbeatSeconds, TimeUnit.SECONDS);

            Instant statsFrom = Instant.now();
            Instant scanFrom = from.minus(Duration.ofDays(scanLateDays));
            Instant scanTo = to.plus(Duration.ofDays(scanLateDays));
            BatchState state = new BatchState(run, pipeline.context());
            Cursor cursor = null;
            while (!stopping) {
                ClickHouseDenoiseRepository.EventBatch batch =
                        clickHouse.loadEventsInRange(from, to, scanFrom, scanTo, cursor, batchSize);
                if (batch == null || batch.lastCursor() == null || batch.events().isEmpty()) {
                    break;
                }
                state.process(batch.events());
                cursor = batch.lastCursor();
            }
            state.flush();

            run.scannedEvents = state.scanned;
            run.suppressedEvents = state.suppressed;
            run.keptEvents = state.kept;
            ClickHouseDenoiseRepository.MergedStats merged =
                    clickHouse.mergedStats(statsFrom, Instant.now());
            run.mergedClusters = merged.mergedClusters();
            run.mergedEvents = merged.mergedEvents();
            runtimeRepository.finishRun(run, "SUCCEEDED", null);
            maybeCleanup();
        } catch (RuntimeException exception) {
            try {
                runtimeRepository.finishRun(run, "FAILED", exception.getMessage());
            } catch (RuntimeException ignored) {
            }
        } finally {
            if (heartbeatTask != null) {
                heartbeatTask.cancel(false);
            }
            try {
                runtimeRepository.releaseLease(workerId);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private void maybeCleanup() {
        long now = System.currentTimeMillis();
        long previous = lastCleanup.get();
        if (now - previous < TimeUnit.DAYS.toMillis(1)
                || !lastCleanup.compareAndSet(previous, now)) {
            return;
        }
        try {
            runtimeRepository.cleanup(retentionDays);
            auditRepository.cleanup(retentionDays);
        } catch (RuntimeException ignored) {
        }
    }

    private final class BatchState {
        private final RunRecord run;
        private final DenoisePipeline.PipelineContext context;
        private long scanned;
        private long suppressed;
        private long kept;
        private final Set<String> dirtyResults = new LinkedHashSet<>();

        private BatchState(RunRecord run, DenoisePipeline.PipelineContext context) {
            this.run = run;
            this.context = context;
        }

        private void process(List<RawEvent> events) {
            DenoisePipeline.BatchOutcome outcome =
                    pipeline.process(run, events, context);
            scanned += outcome.scannedEvents();
            suppressed += outcome.suppressedEvents();
            kept += outcome.keptEvents();
            dirtyResults.addAll(outcome.affectedResultIds());
            if (dirtyResults.size() >= maxDirtyResults) {
                flush();
            }
        }

        private void flush() {
            if (dirtyResults.isEmpty()) {
                return;
            }
            List<String> ids = new ArrayList<>(dirtyResults);
            dirtyResults.clear();
            for (int start = 0; start < ids.size(); start += maxDirtyResults) {
                pipeline.aggregateResults(run,
                        ids.subList(start, Math.min(start + maxDirtyResults, ids.size())),
                        context);
            }
        }
    }

    @Override
    public void destroy() {
        stopping = true;
        if (scheduler != null) {
            scheduler.shutdown();
        }
        if (heartbeat != null) {
            heartbeat.shutdown();
        }
        try {
            if (scheduler != null) {
                if (!scheduler.awaitTermination(10, TimeUnit.SECONDS)) {
                    scheduler.shutdownNow();
                }
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            if (scheduler != null) {
                scheduler.shutdownNow();
            }
        }
        try {
            runtimeRepository.releaseLease(workerId);
        } catch (RuntimeException ignored) {
        }
    }
}
