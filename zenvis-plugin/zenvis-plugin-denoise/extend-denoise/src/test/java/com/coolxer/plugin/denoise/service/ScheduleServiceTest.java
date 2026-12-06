package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.model.ApiModels.ScheduleUpsert;
import com.coolxer.plugin.denoise.model.ApiModels.ScheduleView;
import com.coolxer.plugin.denoise.model.EngineModels.ScheduleRecord;
import com.coolxer.plugin.denoise.repository.RuntimeRepository;
import com.coolxer.plugin.denoise.repository.ScheduleRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ScheduleServiceTest {

    private final ScheduleRepository scheduleRepository = mock(ScheduleRepository.class);
    private final RuntimeRepository runtimeRepository = mock(RuntimeRepository.class);
    private final AuditService auditService = mock(AuditService.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private final TransactionStatus transactionStatus = mock(TransactionStatus.class);
    private final ScheduleService service = new ScheduleService(scheduleRepository,
            runtimeRepository, auditService, transactionManager);

    @Test
    void nextOccurrenceUsesShanghaiAndFiveFieldCron() {
        ScheduleRecord config = schedule();

        Instant next = service.nextOccurrence(config, Instant.parse("2026-11-29T00:00:00Z"));

        assertEquals(Instant.parse("2026-11-29T16:10:00Z"), next);
    }

    @Test
    void latestDueOccurrenceReturnsMostRecentPastOccurrence() {
        ScheduleRecord config = schedule();

        Instant latest = service.latestDueOccurrence(config, Instant.parse("2026-11-29T16:05:00Z"));

        assertEquals(Instant.parse("2026-11-28T16:10:00Z"), latest);
    }

    @Test
    void windowUsesConfiguredDayOffsets() {
        ScheduleRecord config = schedule();

        ScheduleService.Window window = service.window(
                config, Instant.parse("2026-11-28T16:10:00Z"));

        assertEquals(Instant.parse("2026-11-27T16:10:00Z"), window.from());
        assertEquals(Instant.parse("2026-11-28T16:10:00Z"), window.to());
    }

    @Test
    void viewExposesScheduleAndSuggestedManualWindow() {
        ScheduleRecord config = schedule();
        when(scheduleRepository.find()).thenReturn(config);

        ScheduleView view = service.view();

        assertTrue(view.enabled());
        assertEquals("10 0 * * *", view.cronExpression());
        assertEquals("Asia/Shanghai", view.timezone());
        assertNotNull(view.nextRunAt());
        assertNotNull(view.suggestedManualFrom());
        assertNotNull(view.suggestedManualTo());
    }

    @Test
    void updateRejectsSixFieldCron() {
        when(scheduleRepository.find()).thenReturn(schedule());

        ApiException exception = assertThrows(ApiException.class,
                () -> service.update(new ScheduleUpsert(true, "0 10 0 * * *",
                        1, 0, 0, 0), AuthService.Operator.system()));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertTrue(exception.getMessage().contains("5 段"));
    }

    @Test
    void updateRejectsNonPositiveWindow() {
        when(scheduleRepository.find()).thenReturn(schedule());

        ApiException exception = assertThrows(ApiException.class,
                () -> service.update(new ScheduleUpsert(true, "10 0 * * *",
                        0, 0, 0, 0), AuthService.Operator.system()));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertTrue(exception.getMessage().contains("开始偏移"));
    }

    @Test
    void updateRejectsHourOffsetOutOfRange() {
        when(scheduleRepository.find()).thenReturn(schedule());

        ApiException exception = assertThrows(ApiException.class,
                () -> service.update(new ScheduleUpsert(true, "10 0 * * *",
                        1, 24, 0, 0), AuthService.Operator.system()));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertTrue(exception.getMessage().contains("0–23"));
    }

    @Test
    void updatePersistsValidConfigAndReportsIt() {
        ScheduleRecord current = schedule();
        when(scheduleRepository.find()).thenReturn(current);
        when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        ScheduleUpsert request = new ScheduleUpsert(false, "30 1 * * *", 2, 3, 0, 0);

        service.update(request, AuthService.Operator.system());

        verify(scheduleRepository).update(any(ScheduleRecord.class), any());
        verify(auditService).record(any(), any(), any(), any(), any(), any(), any());
    }

    private static ScheduleRecord schedule() {
        ScheduleRecord config = new ScheduleRecord();
        config.enabled = true;
        config.cronExpression = "10 0 * * *";
        config.startOffsetDays = 1;
        config.startOffsetHours = 0;
        config.endOffsetDays = 0;
        config.endOffsetHours = 0;
        return config;
    }
}
