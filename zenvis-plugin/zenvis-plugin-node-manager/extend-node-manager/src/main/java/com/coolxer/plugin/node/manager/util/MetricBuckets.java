package com.coolxer.plugin.node.manager.util;

public final class MetricBuckets {

    private MetricBuckets() {
    }

    public static int clampHours(int hours) {
        return Math.max(1, Math.min(720, hours));
    }

    public static int bucketMinutes(int hours) {
        int safeHours = clampHours(hours);
        if (safeHours <= 1) {
            return 1;
        }
        if (safeHours <= 6) {
            return 5;
        }
        if (safeHours <= 24) {
            return 15;
        }
        if (safeHours <= 168) {
            return 60;
        }
        return 240;
    }
}
