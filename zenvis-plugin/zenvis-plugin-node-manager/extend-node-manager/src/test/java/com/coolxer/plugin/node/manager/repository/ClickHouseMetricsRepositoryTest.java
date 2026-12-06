package com.coolxer.plugin.node.manager.repository;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClickHouseMetricsRepositoryTest {

    @Test
    void aggregateSqlComputesPercentagesOutsideAggregateAliases() {
        String sql = ClickHouseMetricsRepository.aggregateSql(15);

        assertTrue(sql.contains("sum(memory_total_bytes) AS memory_total_bytes"));
        assertTrue(sql.contains("CASE WHEN memory_total_bytes > 0"));
        assertTrue(sql.contains("CASE WHEN disk_total_bytes > 0"));
        assertFalse(sql.contains("CASE WHEN sum("));
        assertTrue(sql.contains("GROUP BY bucket, node_uid"));
        assertTrue(sql.contains(") GROUP BY bucket)"));
        assertTrue(sql.contains("fromUnixTimestamp64Milli(:fromMillis)"));
        assertTrue(sql.contains("fromUnixTimestamp64Milli(:toMillis)"));
        assertFalse(sql.contains("collect_time >= :from"));
    }

    @Test
    void aggregateSqlClampsBucketMinutes() {
        assertTrue(ClickHouseMetricsRepository.aggregateSql(0).contains("INTERVAL 1 MINUTE"));
        assertTrue(ClickHouseMetricsRepository.aggregateSql(5000).contains("INTERVAL 1440 MINUTE"));
    }
}
