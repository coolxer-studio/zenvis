package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.repository.ClickHouseDenoiseRepository;
import com.coolxer.plugin.denoise.repository.RuntimeRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class QueryServiceTest {

    private final ClickHouseDenoiseRepository clickHouse = mock(ClickHouseDenoiseRepository.class);
    private final QueryService service = new QueryService(clickHouse, mock(RuntimeRepository.class));

    @Test
    void eventsDefaultToLastSevenDays() {
        service.events(null, null, null, null, null, null, 1, 20);

        assertDefaultSpan(Duration.ofDays(7), captureEventsRange());
    }

    @Test
    void resultsDefaultToLastSevenDays() {
        service.results(null, null, null, null, null, null, 1, 20);

        assertDefaultSpan(Duration.ofDays(7), captureResultsRange());
    }

    private Duration captureEventsRange() {
        ArgumentCaptor<Instant> from = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Instant> to = ArgumentCaptor.forClass(Instant.class);
        verify(clickHouse).searchEvents(from.capture(), to.capture(), isNull(), isNull(),
                isNull(), isNull(), eq(true), eq(1), eq(20));
        return Duration.between(from.getValue(), to.getValue());
    }

    private Duration captureResultsRange() {
        ArgumentCaptor<Instant> from = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Instant> to = ArgumentCaptor.forClass(Instant.class);
        verify(clickHouse).searchResults(from.capture(), to.capture(), isNull(), isNull(),
                isNull(), isNull(), eq(true), eq(1), eq(20));
        return Duration.between(from.getValue(), to.getValue());
    }

    private void assertDefaultSpan(Duration expected, Duration actual) {
        assertTrue(actual.compareTo(expected) >= 0
                        && actual.compareTo(expected.plusSeconds(5)) <= 0,
                "expected default span " + expected + " but was " + actual);
    }
}
