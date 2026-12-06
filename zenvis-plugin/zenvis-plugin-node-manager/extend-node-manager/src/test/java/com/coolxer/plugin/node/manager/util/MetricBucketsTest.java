package com.coolxer.plugin.node.manager.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MetricBucketsTest {

    @Test
    void bucketMinutesFollowsOverviewRanges() {
        assertEquals(1, MetricBuckets.bucketMinutes(1));
        assertEquals(5, MetricBuckets.bucketMinutes(6));
        assertEquals(15, MetricBuckets.bucketMinutes(24));
        assertEquals(60, MetricBuckets.bucketMinutes(168));
        assertEquals(240, MetricBuckets.bucketMinutes(720));
    }

    @Test
    void hoursAreClamped() {
        assertEquals(1, MetricBuckets.clampHours(0));
        assertEquals(1, MetricBuckets.clampHours(-10));
        assertEquals(720, MetricBuckets.clampHours(9999));
    }
}
