package com.coolxer.plugin.denoise.repository;

import com.coolxer.plugin.denoise.model.EngineModels.RunRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RuntimeRepositoryTest {

    @Test
    void finishRunBuildsValidUpdateStatement() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(1);
        RuntimeRepository repository = new RuntimeRepository(jdbc);
        RunRecord run = new RunRecord();
        run.runId = "run-test";
        run.scannedEvents = 3;
        run.suppressedEvents = 1;
        run.keptEvents = 2;
        run.mergedClusters = 1;
        run.mergedEvents = 2;

        repository.finishRun(run, "SUCCEEDED", null);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), any(MapSqlParameterSource.class));
        assertTrue(sql.getValue().contains("WHERE run_id = :runId"));
        assertFalse(sql.getValue().contains(", WHERE"));
    }
}
