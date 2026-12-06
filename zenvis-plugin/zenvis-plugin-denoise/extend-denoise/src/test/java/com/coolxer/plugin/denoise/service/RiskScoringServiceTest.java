package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.model.EngineModels.ScoreProfileRecord;
import com.coolxer.plugin.denoise.repository.ScoreProfileRepository;
import com.coolxer.plugin.denoise.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RiskScoringServiceTest {

    private ScoreProfileRepository repository;
    private RiskScoringService service;

    @BeforeEach
    void setUp() {
        repository = mock(ScoreProfileRepository.class);
        when(repository.active()).thenReturn(null);
        service = new RiskScoringService(repository);
    }

    @Test
    void defaultWeightsSumToHundred() {
        JsonNode weights = JsonSupport.readTree(ScoreProfileService.DEFAULT_WEIGHTS);
        double sum = weights.path("severity").asDouble()
                + weights.path("confidence").asDouble()
                + weights.path("asset_criticality").asDouble()
                + weights.path("attack_stage").asDouble()
                + weights.path("frequency").asDouble()
                + weights.path("breadth").asDouble();
        assertEquals(100.0, sum, 0.0001);
    }

    @Test
    void appliesDefaultMappingsAndDimensions() {
        RiskScoringService.ScoreOutcome score = service.score(
                "CRITICAL", 1.0, "CRITICAL", "IMPACT", 1, 1, 1, 1, 1);
        assertEquals(80, score.riskScore());
        assertEquals("P1", score.priority());

        RiskScoringService.ScoreOutcome maximum = service.score(
                "CRITICAL", 1.0, "CRITICAL", "IMPACT", 100, 20, 20, 20, 20);
        assertEquals(100, maximum.riskScore());
        assertEquals("P0", maximum.priority());
    }

    @Test
    void missingConfidenceDefaultsToHalf() {
        RiskScoringService.ScoreOutcome score = service.score(
                "HIGH", null, "UNKNOWN", "UNKNOWN", 1, 1, 1, 1, 1);
        assertEquals(24 + 10 + 5 + 3, score.riskScore());
        assertEquals("P3", score.priority());
    }

    @Test
    void thresholdBoundariesAreStable() {
        assertEquals("P0", scoreWithRawSeverity(85).priority());
        assertEquals("P1", scoreWithRawSeverity(84).priority());
        assertEquals("P1", scoreWithRawSeverity(70).priority());
        assertEquals("P2", scoreWithRawSeverity(69).priority());
        assertEquals("P2", scoreWithRawSeverity(50).priority());
        assertEquals("P3", scoreWithRawSeverity(49).priority());
    }

    @Test
    void breakdownContainsAllDimensionsAndWeights() {
        RiskScoringService.ScoreOutcome score = service.score(
                "HIGH", 0.8, "MEDIUM", "EXECUTION", 5, 2, 2, 3, 2);
        JsonNode breakdown = JsonSupport.readTree(score.scoreBreakdown());
        for (String dimension : new String[]{"severity", "confidence", "asset_criticality",
                "attack_stage", "frequency", "breadth"}) {
            assertTrue(breakdown.has(dimension), dimension);
            assertTrue(breakdown.get(dimension).has("score"), dimension);
        }
        assertTrue(breakdown.has("total"));
        assertTrue(breakdown.has("weights"));
        assertTrue(score.priorityReason().contains("风险分"));
    }

    private RiskScoringService.ScoreOutcome scoreWithRawSeverity(double rawSeverity) {
        ScoreProfileRecord profile = new ScoreProfileRecord();
        profile.weights = ScoreProfileService.DEFAULT_WEIGHTS;
        profile.mappings = "{\"confidence_default\":0.0,"
                + "\"severity\":{\"CRITICAL\":" + rawSeverity + ",\"UNKNOWN\":0},"
                + "\"asset_criticality\":{\"UNKNOWN\":0},"
                + "\"attack_stage\":{\"UNKNOWN\":0},"
                + "\"frequency\":[{\"min\":1,\"max\":1,\"score\":0}],"
                + "\"breadth\":[{\"min\":1,\"max\":1,\"score\":0}]}";
        profile.thresholds = ScoreProfileService.DEFAULT_THRESHOLDS;
        when(repository.active()).thenReturn(profile);
        return service.score("CRITICAL", 0.0, "UNKNOWN", "UNKNOWN", 1, 1, 1, 1, 1);
    }
}
