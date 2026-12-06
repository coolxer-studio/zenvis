package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.model.ApiModels.RunRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RunView;
import com.coolxer.plugin.denoise.model.EngineModels.RawEvent;
import com.coolxer.plugin.denoise.model.EngineModels.RunRecord;
import com.coolxer.plugin.denoise.model.EngineModels.ScheduleRecord;
import com.coolxer.plugin.denoise.repository.AuditRepository;
import com.coolxer.plugin.denoise.repository.ClickHouseDenoiseRepository;
import com.coolxer.plugin.denoise.repository.RuntimeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DenoiseWorkerTest {

    private final RuntimeRepository runtimeRepository = mock(RuntimeRepository.class);
    private final ClickHouseDenoiseRepository clickHouse = mock(ClickHouseDenoiseRepository.class);
    private final DenoisePipeline pipeline = mock(DenoisePipeline.class);
    private final AuditRepository auditRepository = mock(AuditRepository.class);
    private final AuditService auditService = mock(AuditService.class);
    private final RunService runService = mock(RunService.class);
    private final ScheduleService scheduleService = mock(ScheduleService.class);
    private final DenoiseWorker worker = new DenoiseWorker(runtimeRepository, clickHouse, pipeline,
            auditRepository, auditService, runService, scheduleService,
            30, 30, 20000, 120, 30, 180, 200000, 7);

    @BeforeEach
    void stubMergedStats() {
        when(clickHouse.mergedStats(any(), any()))
                .thenReturn(new ClickHouseDenoiseRepository.MergedStats(0, 0));
    }

    @Test
    void manualTriggerRejectsAutoMode() {
        ApiException exception = assertThrows(ApiException.class,
                () -> worker.triggerManual(new RunRequest("AUTO", null, null),
                        AuthService.Operator.system()));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        verify(runtimeRepository, never()).createRun(any(), any(), any(), any());
    }

    @Test
    void manualTriggerRejectsFutureEnd() {
        String from = Instant.now().minusSeconds(3600).toString();
        String to = Instant.now().plusSeconds(3600).toString();

        ApiException exception = assertThrows(ApiException.class,
                () -> worker.triggerManual(new RunRequest("MANUAL", from, to),
                        AuthService.Operator.system()));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("to_time 不能晚于当前时间", exception.getMessage());
    }

    @Test
    void manualTriggerConflictsWhenAnotherInstanceHoldsLease() {
        String from = Instant.now().minusSeconds(3600).toString();
        String to = Instant.now().toString();
        when(runtimeRepository.tryAcquireLease(anyString(), anyInt())).thenReturn(false);

        ApiException exception = assertThrows(ApiException.class,
                () -> worker.triggerManual(new RunRequest("MANUAL", from, to),
                        AuthService.Operator.system()));

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        verify(runtimeRepository, never()).createRun(any(), any(), any(), any());
    }

    @Test
    void manualTriggerAcceptsHistoricalRangeWithoutLimits() throws Exception {
        String from = "2024-01-01T00:00:00Z";
        String to = "2026-01-01T00:00:00Z";
        when(runtimeRepository.tryAcquireLease(anyString(), anyInt())).thenReturn(true);
        when(runtimeRepository.findRun(anyString())).thenReturn(null);
        when(runService.toView(any())).thenReturn(runView());
        DenoisePipeline.PipelineContext context =
                new DenoisePipeline.PipelineContext(List.of(), List.of(), null);
        when(pipeline.context()).thenReturn(context);
        when(clickHouse.loadEventsInRange(any(), any(), any(), any(), any(), anyInt()))
                .thenReturn(new ClickHouseDenoiseRepository.EventBatch(null, List.of()));

        worker.afterPropertiesSet();
        try {
            worker.triggerManual(new RunRequest("MANUAL", from, to),
                    AuthService.Operator.system());
            verify(runtimeRepository).createRun(any(RunRecord.class),
                    eq(Instant.parse(from)), eq(Instant.parse(to)), isNull());
        } finally {
            worker.destroy();
        }
    }

    @Test
    void auditFailureFinishesRunAndReleasesLease() {
        String from = Instant.now().minusSeconds(3600).toString();
        String to = Instant.now().toString();
        when(runtimeRepository.tryAcquireLease(anyString(), anyInt())).thenReturn(true);
        when(runtimeRepository.findRun(anyString())).thenReturn(null);
        when(runService.toView(any())).thenReturn(runView());
        doThrow(ApiException.unavailable("审计不可用")).when(auditService)
                .record(any(), anyString(), anyString(), anyString(), any(), any(), anyString());

        assertThrows(ApiException.class,
                () -> worker.triggerManual(new RunRequest("MANUAL", from, to),
                        AuthService.Operator.system()));

        verify(runtimeRepository).finishRun(any(), eq("FAILED"), eq("触发运行审计失败"));
        verify(runtimeRepository).releaseLease(anyString());
    }

    @Test
    void rangeExecutionUsesEventTimeWindowWithReceivedAtPartitionFilter() throws Exception {
        when(runtimeRepository.tryAcquireLease(anyString(), anyInt())).thenReturn(true);
        RawEvent event = new RawEvent();
        event.eventUid = "evt-00000001";
        event.insertTime = "2026-11-25 16:00:00.000";
        event.zenvisId = "00000000-0000-0000-0000-000000000001";
        when(clickHouse.loadEventsInRange(any(), any(), any(), any(), any(), anyInt()))
                .thenReturn(new ClickHouseDenoiseRepository.EventBatch(
                        new com.coolxer.plugin.denoise.model.EngineModels.Cursor(
                                "2026-11-25T16:00:00Z", event.zenvisId), List.of(event)))
                .thenReturn(new ClickHouseDenoiseRepository.EventBatch(null, List.of()));
        DenoisePipeline.PipelineContext context =
                new DenoisePipeline.PipelineContext(List.of(), List.of(), null);
        when(pipeline.context()).thenReturn(context);
        when(pipeline.process(any(), anyList(), eq(context)))
                .thenReturn(new DenoisePipeline.BatchOutcome(1, 0, 1, Set.of("result-1")));
        when(clickHouse.mergedStats(any(), any()))
                .thenReturn(new ClickHouseDenoiseRepository.MergedStats(3, 5));

        RunRecord run = new RunRecord();
        run.runId = "run-test";
        run.mode = "AUTO";
        run.scheduledFor = "2026-11-26T00:10:00Z";
        Instant from = Instant.parse("2026-11-25T00:10:00Z");
        Instant to = Instant.parse("2026-11-26T00:10:00Z");
        Method execute = DenoiseWorker.class.getDeclaredMethod("execute", RunRecord.class,
                Instant.class, Instant.class);
        execute.setAccessible(true);
        worker.afterPropertiesSet();
        try {
            execute.invoke(worker, run, from, to);
        } finally {
            worker.destroy();
        }

        verify(clickHouse).loadEventsInRange(eq(from), eq(to),
                eq(from.minus(Duration.ofDays(7))), eq(to.plus(Duration.ofDays(7))),
                isNull(), anyInt());
        verify(pipeline).aggregateResults(any(), eq(List.of("result-1")), eq(context));
        verify(runtimeRepository).finishRun(any(), eq("SUCCEEDED"), isNull());
        assertEquals(1, run.scannedEvents);
        assertEquals(3, run.mergedClusters);
        assertEquals(5, run.mergedEvents);
    }

    @Test
    void dirtyResultsAreAggregatedInShardsWithoutRepeatingResults() throws Exception {
        when(runtimeRepository.tryAcquireLease(anyString(), anyInt())).thenReturn(true);
        RawEvent first = new RawEvent();
        first.eventUid = "evt-00000001";
        RawEvent second = new RawEvent();
        second.eventUid = "evt-00000002";
        RawEvent third = new RawEvent();
        third.eventUid = "evt-00000003";
        when(clickHouse.loadEventsInRange(any(), any(), any(), any(), any(), anyInt()))
                .thenReturn(new ClickHouseDenoiseRepository.EventBatch(
                                new com.coolxer.plugin.denoise.model.EngineModels.Cursor(
                                        "2026-11-25T16:00:00Z",
                                        "00000000-0000-0000-0000-000000000001"), List.of(first)))
                .thenReturn(new ClickHouseDenoiseRepository.EventBatch(
                                new com.coolxer.plugin.denoise.model.EngineModels.Cursor(
                                        "2026-11-25T16:00:01Z",
                                        "00000000-0000-0000-0000-000000000002"), List.of(second)))
                .thenReturn(new ClickHouseDenoiseRepository.EventBatch(
                                new com.coolxer.plugin.denoise.model.EngineModels.Cursor(
                                        "2026-11-25T16:00:02Z",
                                        "00000000-0000-0000-0000-000000000003"), List.of(third)))
                .thenReturn(new ClickHouseDenoiseRepository.EventBatch(null, List.of()));
        DenoisePipeline.PipelineContext context =
                new DenoisePipeline.PipelineContext(List.of(), List.of(), null);
        when(pipeline.context()).thenReturn(context);
        when(pipeline.process(any(), anyList(), eq(context)))
                .thenReturn(new DenoisePipeline.BatchOutcome(1, 0, 1, Set.of("result-a")))
                .thenReturn(new DenoisePipeline.BatchOutcome(1, 0, 1, Set.of("result-b")))
                .thenReturn(new DenoisePipeline.BatchOutcome(1, 0, 1, Set.of("result-c")));
        when(clickHouse.mergedStats(any(), any()))
                .thenReturn(new ClickHouseDenoiseRepository.MergedStats(0, 0));
        DenoiseWorker shardedWorker = new DenoiseWorker(runtimeRepository, clickHouse, pipeline,
                auditRepository, auditService, runService, scheduleService,
                30, 30, 20000, 120, 30, 180, 2, 0);

        RunRecord run = new RunRecord();
        run.runId = "run-sharded";
        run.mode = "AUTO";
        Instant from = Instant.parse("2026-11-25T00:00:00Z");
        Instant to = Instant.parse("2026-11-26T00:00:00Z");
        Method execute = DenoiseWorker.class.getDeclaredMethod("execute", RunRecord.class,
                Instant.class, Instant.class);
        execute.setAccessible(true);
        shardedWorker.afterPropertiesSet();
        try {
            execute.invoke(shardedWorker, run, from, to);
        } finally {
            shardedWorker.destroy();
        }

        verify(pipeline).aggregateResults(any(), eq(List.of("result-a", "result-b")), eq(context));
        verify(pipeline).aggregateResults(any(), eq(List.of("result-c")), eq(context));
        assertEquals(3, run.scannedEvents);
    }

    @Test
    void scheduledTickCreatesLatestDueWindowOnce() throws Exception {
        ScheduleRecord config = enabledSchedule();
        Instant due = Instant.parse("2026-11-26T00:10:00Z");
        Instant from = Instant.parse("2026-11-25T00:10:00Z");
        Instant to = due;
        RunRecord existing = new RunRecord();
        existing.runId = "run-existing";
        existing.mode = "AUTO";
        existing.scheduledFor = due.toString();
        existing.status = "SUCCEEDED";
        when(scheduleService.current()).thenReturn(config);
        when(scheduleService.latestDueOccurrence(eq(config), any())).thenReturn(due);
        when(scheduleService.window(config, due)).thenReturn(new ScheduleService.Window(from, to));
        when(runtimeRepository.lease()).thenReturn(new RuntimeRepository.LeaseInfo(null, null));
        when(runtimeRepository.findScheduledRun(due)).thenReturn(null, null, existing);
        when(runtimeRepository.tryAcquireLease(anyString(), anyInt())).thenReturn(true);
        DenoisePipeline.PipelineContext context =
                new DenoisePipeline.PipelineContext(List.of(), List.of(), null);
        when(pipeline.context()).thenReturn(context);
        when(clickHouse.loadEventsInRange(any(), any(), any(), any(), any(), anyInt()))
                .thenReturn(new ClickHouseDenoiseRepository.EventBatch(null, List.of()));

        worker.afterPropertiesSet();
        try {
            Method tick = DenoiseWorker.class.getDeclaredMethod("scheduledTick");
            tick.setAccessible(true);
            tick.invoke(worker);
            verify(runtimeRepository).createRun(any(RunRecord.class), eq(from), eq(to), eq(due));
        } finally {
            worker.destroy();
        }
    }

    @Test
    void scheduledTickSkipsExistingOccurrence() throws Exception {
        ScheduleRecord config = enabledSchedule();
        Instant due = Instant.parse("2026-11-26T00:10:00Z");
        RunRecord existing = new RunRecord();
        existing.runId = "run-existing";
        existing.scheduledFor = due.toString();
        when(scheduleService.current()).thenReturn(config);
        when(scheduleService.latestDueOccurrence(eq(config), any())).thenReturn(due);
        when(runtimeRepository.lease()).thenReturn(new RuntimeRepository.LeaseInfo(null, null));
        when(runtimeRepository.findScheduledRun(due)).thenReturn(existing);

        Method tick = DenoiseWorker.class.getDeclaredMethod("scheduledTick");
        tick.setAccessible(true);
        tick.invoke(worker);

        verify(runtimeRepository, never()).createRun(any(), any(), any(), any());
        verify(runtimeRepository, never()).tryAcquireLease(anyString(), anyInt());
    }

    @Test
    void scheduledTickDoesNothingWhenDisabled() throws Exception {
        ScheduleRecord config = enabledSchedule();
        config.enabled = false;
        when(scheduleService.current()).thenReturn(config);
        when(runtimeRepository.lease()).thenReturn(new RuntimeRepository.LeaseInfo(null, null));

        Method tick = DenoiseWorker.class.getDeclaredMethod("scheduledTick");
        tick.setAccessible(true);
        tick.invoke(worker);

        verify(runtimeRepository, never()).createRun(any(), any(), any(), any());
        verify(scheduleService, never()).latestDueOccurrence(any(), any());
    }

    @Test
    void scheduledTickWaitsWithoutQueueingWhenLeaseIsHeld() throws Exception {
        ScheduleRecord config = enabledSchedule();
        Instant due = Instant.parse("2026-11-26T00:10:00Z");
        when(scheduleService.current()).thenReturn(config);
        when(scheduleService.latestDueOccurrence(eq(config), any())).thenReturn(due);
        when(runtimeRepository.lease()).thenReturn(new RuntimeRepository.LeaseInfo(null, null));
        when(runtimeRepository.findScheduledRun(due)).thenReturn(null);
        when(runtimeRepository.tryAcquireLease(anyString(), anyInt())).thenReturn(false);

        Method tick = DenoiseWorker.class.getDeclaredMethod("scheduledTick");
        tick.setAccessible(true);
        tick.invoke(worker);

        verify(runtimeRepository).tryAcquireLease(anyString(), anyInt());
        verify(runtimeRepository, never()).createRun(any(), any(), any(), any());
    }

    @Test
    void failedScheduledOccurrenceIsNotRetried() throws Exception {
        ScheduleRecord config = enabledSchedule();
        Instant due = Instant.parse("2026-11-26T00:10:00Z");
        RunRecord failed = new RunRecord();
        failed.runId = "run-failed";
        failed.mode = "AUTO";
        failed.scheduledFor = due.toString();
        failed.status = "FAILED";
        when(scheduleService.current()).thenReturn(config);
        when(scheduleService.latestDueOccurrence(eq(config), any())).thenReturn(due);
        when(runtimeRepository.lease()).thenReturn(new RuntimeRepository.LeaseInfo(null, null));
        when(runtimeRepository.findScheduledRun(due)).thenReturn(failed);

        Method tick = DenoiseWorker.class.getDeclaredMethod("scheduledTick");
        tick.setAccessible(true);
        tick.invoke(worker);

        verify(runtimeRepository, never()).createRun(any(), any(), any(), any());
        verify(runtimeRepository, never()).tryAcquireLease(anyString(), anyInt());
    }

    private static ScheduleRecord enabledSchedule() {
        ScheduleRecord config = new ScheduleRecord();
        config.enabled = true;
        config.cronExpression = "10 0 * * *";
        config.startOffsetDays = 1;
        config.endOffsetDays = 0;
        return config;
    }

    private static RunView runView() {
        return new RunView("run-1", "MANUAL", "RUNNING", null, null, null, null, null,
                0, 0, 0, 0, 0, null, "system");
    }
}
