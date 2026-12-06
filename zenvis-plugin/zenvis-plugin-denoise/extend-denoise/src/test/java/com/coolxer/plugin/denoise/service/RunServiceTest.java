package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.api.ApiException;
import com.coolxer.plugin.denoise.model.ApiModels.RunDetail;
import com.coolxer.plugin.denoise.model.EngineModels.RunRecord;
import com.coolxer.plugin.denoise.repository.RuntimeRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RunServiceTest {

    private final RuntimeRepository repository = mock(RuntimeRepository.class);
    private final RunService service = new RunService(repository);

    @Test
    void detailMapsRangeDurationAndOperator() {
        RunRecord record = new RunRecord();
        record.runId = "run-1";
        record.mode = "MANUAL";
        record.status = "SUCCEEDED";
        record.startedAt = "2026-11-25T10:00:00Z";
        record.finishedAt = "2026-11-25T10:02:30Z";
        record.scannedEvents = 100;
        record.suppressedEvents = 30;
        record.keptEvents = 70;
        record.mergedClusters = 5;
        record.mergedEvents = 20;
        record.operator = "admin(1)";
        record.rangeFrom = "2026-11-24T00:00:00Z";
        record.rangeTo = "2026-11-24T06:00:00Z";
        record.scheduledFor = "2026-11-25T00:00:00Z";
        record.createdAt = "2026-11-25T10:00:00Z";
        when(repository.findRun("run-1")).thenReturn(record);

        RunDetail detail = service.detail("run-1");

        assertEquals("run-1", detail.runId());
        assertEquals(150L, detail.durationSeconds());
        assertEquals(100, detail.scannedEvents());
        assertEquals(record.rangeFrom, detail.rangeFrom());
        assertEquals(record.rangeTo, detail.rangeTo());
        assertEquals(record.scheduledFor, detail.scheduledFor());
        assertEquals("admin(1)", detail.operator());
        assertNull(detail.errorMessage());
    }

    @Test
    void detailLeavesDurationEmptyWhileRunning() {
        RunRecord record = new RunRecord();
        record.runId = "run-2";
        record.status = "RUNNING";
        record.startedAt = "2026-11-25T10:00:00Z";
        when(repository.findRun("run-2")).thenReturn(record);

        assertNull(service.detail("run-2").durationSeconds());
    }

    @Test
    void detailRejectsExpiredOrMissingRun() {
        when(repository.findRun("run-missing")).thenReturn(null);

        ApiException exception = assertThrows(ApiException.class,
                () -> service.detail("run-missing"));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
    }
}
