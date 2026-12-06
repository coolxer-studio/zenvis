package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.model.ApiModels.ClusterSummary;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NodeRepositoryTest {

    private NodeRepository repository;
    private NamedParameterJdbcTemplate jdbc;

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:nm_node_repo_" + System.nanoTime()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            Path migrations = Path.of("..", "plugin-node-manager", "03_api", "migrations", "mysql");
            statement.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTimestamp(int precision) { return java.sql.Timestamp.from(java.time.Instant.now()); }'");
            statement.execute(Files.readString(migrations.resolve("V001__init_node_manager_1_0_0.sql")));
            statement.execute("INSERT INTO t_nm_node (node_uid, agent_id, name, node_type, agent_url, "
                    + "status, enabled) VALUES ('uid-1', 'agent-1', 'node-1', 'HOST', "
                    + "'http://10.0.0.12:18471', 'UNKNOWN', 1)");
        }
        jdbc = new NamedParameterJdbcTemplate(dataSource);
        repository = new NodeRepository(jdbc);
    }

    @Test
    void markOnlinePersistsCapacityAndAddresses() {
        Map<String, Object> health = new LinkedHashMap<>();
        health.put("agent_version", "1.0.0");

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("os", "linux");
        metrics.put("arch", "amd64");
        metrics.put("hostname", "node-1");
        metrics.put("platform", "ubuntu");
        metrics.put("ip_address", "10.0.0.12");
        metrics.put("ip_addresses", List.of("10.0.0.12", "2001:db8::12"));
        metrics.put("cpu_cores", 8);
        metrics.put("uptime_seconds", 86400);
        metrics.put("cpu_percent", 19.6875);
        metrics.put("memory_total_bytes", 34359738368L);
        metrics.put("memory_used_bytes", 17179869184L);
        metrics.put("memory_percent", 50.0);
        metrics.put("disk_total_bytes", 536870912000L);
        metrics.put("disk_used_bytes", 161061273600L);
        metrics.put("disk_percent", 30.0);

        repository.markOnline(1, health, metrics);
        NodeView node = repository.find(1);

        assertEquals("10.0.0.12", node.ipAddress());
        assertEquals(List.of("10.0.0.12", "2001:db8::12"), node.ipAddresses());
        assertEquals(8, node.cpuCores());
        assertEquals(34359738368L, node.memoryTotalBytes());
        assertEquals(17179869184L, node.memoryUsedBytes());
        assertEquals(536870912000L, node.diskTotalBytes());
        assertEquals(161061273600L, node.diskUsedBytes());
        assertEquals("ONLINE", node.status());
    }

    @Test
    void clusterSummaryAggregatesOnlineNodes() {
        insertOnlineNode("uid-2", "agent-2", 4, 20.0, 16L, 8L, 200L, 50L);
        insertOnlineNode("uid-3", "agent-3", 8, 40.0, 32L, 24L, 400L, 100L);
        insertOfflineNode("uid-4", "agent-4");

        ClusterSummary summary = repository.clusterSummary();

        assertEquals(2, summary.onlineNodes());
        assertEquals(12, summary.totalCores());
        assertEquals(30.0, summary.avgCpuPercent());
        assertEquals(48L, summary.memoryTotalBytes());
        assertEquals(32L, summary.memoryUsedBytes());
        assertEquals(66.66666666666667, summary.memoryPercent(), 0.0001);
        assertEquals(600L, summary.diskTotalBytes());
        assertEquals(150L, summary.diskUsedBytes());
        assertEquals(25.0, summary.diskPercent());
    }

    @Test
    void clusterSummaryIsZeroWhenNoOnlineNodes() throws Exception {
        insertOfflineNode("uid-5", "agent-5");
        ClusterSummary summary = repository.clusterSummary();
        assertEquals(0, summary.onlineNodes());
        assertEquals(0.0, summary.avgCpuPercent());
        assertEquals(0L, summary.memoryTotalBytes());
        assertNull(summary.lastSampleTime());
    }

    @Test
    void filtersByGroupAndTagsWithOrSemanticsInsideTags() {
        long groupA = insertGroup("A");
        long groupB = insertGroup("B");
        long tagP = insertTag("p");
        long tagQ = insertTag("q");

        jdbc.update("UPDATE t_nm_node SET group_id = :groupId WHERE id = 1",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("groupId", groupA));
        long node2 = insertNode("uid-2", "agent-2", "UNKNOWN");
        long node3 = insertNode("uid-3", "agent-3", "UNKNOWN");
        long node4 = insertNode("uid-4", "agent-4", "UNKNOWN");
        jdbc.update("UPDATE t_nm_node SET group_id = :groupId WHERE id = :id",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                        .addValue("groupId", groupB).addValue("id", node2));
        jdbc.update("UPDATE t_nm_node SET group_id = :groupId WHERE id = :id",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                        .addValue("groupId", groupA).addValue("id", node3));
        insertNodeTag(1, tagP);
        insertNodeTag(node2, tagP);
        insertNodeTag(node3, tagQ);
        insertNodeTag(node4, tagQ);

        assertEquals(Set.of(1L, node3), ids(repository.list(null, null, groupA, List.of(), null, 1, 20)));
        assertEquals(2, repository.count(null, null, groupA, List.of(), null));
        assertEquals(Set.of(1L, node2), ids(repository.list(null, null, null, List.of(tagP), null, 1, 20)));
        assertEquals(Set.of(1L, node2, node3, node4),
                ids(repository.list(null, null, null, List.of(tagP, tagQ), null, 1, 20)));
        assertEquals(Set.of(1L), ids(repository.list(null, null, groupA, List.of(tagP), null, 1, 20)));
        assertEquals(1, repository.count(null, null, groupA, List.of(tagP), null));
        assertEquals(4, repository.count(null, null, null, List.of(), null));

        List<NodeView> page = repository.list(null, null, groupA, List.of(), null, 1, 1);
        assertEquals(1, page.size());
        assertEquals(2, repository.count(null, null, groupA, List.of(), null));
    }

    private void insertOnlineNode(String uid, String agentId, int cores, double cpu,
                                  long memoryTotal, long memoryUsed, long diskTotal, long diskUsed) {
        repository.markOnline(insertNode(uid, agentId, "ONLINE"),
                Map.of("agent_version", "1.0.0"),
                metrics(cores, cpu, memoryTotal, memoryUsed, diskTotal, diskUsed));
    }

    private void insertOfflineNode(String uid, String agentId) {
        insertNode(uid, agentId, "OFFLINE");
    }

    private long insertNode(String uid, String agentId, String status) {
        jdbc.update("INSERT INTO t_nm_node (node_uid, agent_id, name, node_type, agent_url, status, enabled) "
                        + "VALUES (:uid, :agentId, :name, 'HOST', :url, :status, 1)",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                        .addValue("uid", uid)
                        .addValue("agentId", agentId)
                        .addValue("name", agentId)
                        .addValue("url", "http://" + agentId + ":18471")
                        .addValue("status", status));
        Long id = jdbc.queryForObject("SELECT id FROM t_nm_node WHERE node_uid = :uid",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("uid", uid), Long.class);
        return id == null ? 0 : id;
    }

    private long insertGroup(String name) {
        jdbc.update("INSERT INTO t_nm_group (name) VALUES (:name)",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("name", name));
        Long id = jdbc.queryForObject("SELECT id FROM t_nm_group WHERE name = :name",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("name", name), Long.class);
        return id == null ? 0 : id;
    }

    private long insertTag(String name) {
        jdbc.update("INSERT INTO t_nm_tag (name, color) VALUES (:name, '#112233')",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("name", name));
        Long id = jdbc.queryForObject("SELECT id FROM t_nm_tag WHERE name = :name",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource("name", name), Long.class);
        return id == null ? 0 : id;
    }

    private void insertNodeTag(long nodeId, long tagId) {
        jdbc.update("INSERT INTO t_nm_node_tag (node_id, tag_id) VALUES (:nodeId, :tagId)",
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                        .addValue("nodeId", nodeId).addValue("tagId", tagId));
    }

    private Set<Long> ids(List<NodeView> nodes) {
        Set<Long> result = new HashSet<>();
        for (NodeView node : nodes) {
            result.add(node.id());
        }
        return result;
    }

    private Map<String, Object> metrics(int cores, double cpu, long memoryTotal, long memoryUsed,
                                        long diskTotal, long diskUsed) {
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("cpu_cores", cores);
        metrics.put("cpu_percent", cpu);
        metrics.put("memory_total_bytes", memoryTotal);
        metrics.put("memory_used_bytes", memoryUsed);
        metrics.put("memory_percent", memoryTotal == 0 ? 0.0 : memoryUsed * 100.0 / memoryTotal);
        metrics.put("disk_total_bytes", diskTotal);
        metrics.put("disk_used_bytes", diskUsed);
        metrics.put("disk_percent", diskTotal == 0 ? 0.0 : diskUsed * 100.0 / diskTotal);
        return metrics;
    }
}
