package com.coolxer.plugin.node.manager;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationTest {

    @Test
    void baselineMigrationCreatesFinalSchema() throws Exception {
        String url = "jdbc:h2:mem:nm_migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        String v001 = Files.readString(Path.of("..", "plugin-node-manager", "03_api", "migrations", "mysql",
                "V001__init_node_manager_1_0_0.sql"));
        assertFalse(v001.contains("ALTER TABLE"));
        assertFalse(v001.contains("RENAME TO"));
        assertFalse(v001.contains("t_nm_audit"));
        assertFalse(v001.contains("t_nm_upload"));

        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute(v001);
            try (ResultSet rs = statement.executeQuery(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_name LIKE 't_nm_%'")) {
                rs.next();
                assertEquals(12, rs.getInt(1));
            }
            assertColumnCount(statement, "t_nm_task",
                    new String[]{"record_type", "schedule_mode", "scheduled_time", "trigger_type", "file_id",
                            "cron_expr", "schedule_enabled", "next_run_time", "last_run_time", "last_run_status",
                            "schedule_run_of_task_id", "update_time"}, 12);
            assertColumnCount(statement, "t_nm_node",
                    new String[]{"ip_address", "ip_addresses", "cpu_cores", "memory_total_bytes",
                            "memory_used_bytes", "disk_total_bytes", "disk_used_bytes"}, 7);
            assertColumnCount(statement, "t_nm_task_target",
                    new String[]{"progress_percent", "result_json"}, 2);
            assertColumnCount(statement, "t_nm_file",
                    new String[]{"file_uid", "owner_task_uid", "status", "complete_time"}, 4);
            assertColumnCount(statement, "t_nm_file_part",
                    new String[]{"file_id", "part_no", "chunk_offset", "sha256", "object_key"}, 5);
            assertColumnCount(statement, "t_nm_group", new String[]{"name", "description"}, 2);
            assertColumnCount(statement, "t_nm_group", new String[]{"parent_id", "sort_order"}, 0);
            assertColumnCount(statement, "t_nm_task_event",
                    new String[]{"task_id", "target_id", "event_type", "message", "detail_json"}, 5);

            statement.execute("INSERT INTO t_nm_group (name, description) VALUES ('Production', 'primary')");
            statement.execute("INSERT INTO t_nm_node (node_uid, agent_id, name, node_type, agent_url, "
                    + "group_id, status, enabled) VALUES ('uid-1', 'agent-1', 'node-1', 'HOST', "
                    + "'http://10.0.0.12:18471', 1, 'UNKNOWN', 1)");
            statement.execute("INSERT INTO t_nm_node_credential (node_id, key_id, seed_base64) "
                    + "VALUES (1, 'k-1', 'c2VlZA==')");
            statement.execute("INSERT INTO t_nm_tag (name, color) VALUES ('prod', '#112233')");
            statement.execute("INSERT INTO t_nm_shell_session "
                    + "(session_uid, node_id, agent_session_id, cols, terminal_rows, status) "
                    + "VALUES ('s-1', 1, 'agent-s-1', 120, 32, 'OPEN')");
            statement.execute("INSERT INTO t_nm_file (file_uid, file_name, object_prefix) "
                    + "VALUES ('file-1', 'agent.tar.gz', 'task-files/file-1/')");
            statement.execute("INSERT INTO t_nm_file_part (file_id, part_no, chunk_offset, size, sha256, object_key) "
                    + "VALUES (1, 1, 0, 10, REPEAT('a', 64), 'task-files/file-1/1')");
            statement.execute("INSERT INTO t_nm_task (task_uid, name, task_type, status, record_type, "
                    + "schedule_mode, cron_expr, schedule_enabled, file_id) "
                    + "VALUES ('def-1', 'definition', 'FILE_DISTRIBUTION', 'ENABLED', 'DEFINITION', "
                    + "'CRON', '0 */5 * * * ?', 1, 1)");
            statement.execute("INSERT INTO t_nm_task (task_uid, name, task_type, status, record_type, "
                    + "trigger_type, schedule_run_of_task_id, file_id) "
                    + "VALUES ('run-1', 'run', 'FILE_DISTRIBUTION', 'SUCCESS', 'RUN', 'CRON', 1, 1)");
            statement.execute("INSERT INTO t_nm_task_target (task_id, node_id, node_uid, node_name, "
                    + "status, progress_percent, result_json) VALUES (2, 1, 'uid-1', 'node-1', 'SUCCESS', 100, "
                    + "REPEAT('x', 300000))");
            statement.execute("INSERT INTO t_nm_task_event (task_id, event_type, message, detail_json) "
                    + "VALUES (2, 'RUN_FINISHED', 'done', '{}')");

            try (ResultSet rs = statement.executeQuery(
                    "SELECT record_type, schedule_mode, file_id FROM t_nm_task WHERE task_uid = 'def-1'")) {
                rs.next();
                assertEquals("DEFINITION", rs.getString(1));
                assertEquals("CRON", rs.getString(2));
                assertEquals(1, rs.getInt(3));
            }
            try (ResultSet rs = statement.executeQuery(
                    "SELECT record_type, trigger_type, file_id FROM t_nm_task WHERE task_uid = 'run-1'")) {
                rs.next();
                assertEquals("RUN", rs.getString(1));
                assertEquals("CRON", rs.getString(2));
                assertEquals(1, rs.getInt(3));
            }
            try (ResultSet rs = statement.executeQuery(
                    "SELECT progress_percent, LENGTH(result_json) FROM t_nm_task_target WHERE task_id = 2")) {
                rs.next();
                assertEquals(100, rs.getInt(1));
                assertEquals(300000, rs.getInt(2));
            }
            try (ResultSet rs = statement.executeQuery(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_name IN "
                            + "('t_nm_audit','t_nm_upload','t_nm_upload_part')")) {
                rs.next();
                assertEquals(0, rs.getInt(1));
            }
            try (ResultSet rs = statement.executeQuery(
                    "SELECT COUNT(*) FROM information_schema.indexes WHERE index_name = 'idx_nm_node_group'")) {
                rs.next();
                assertTrue(rs.getInt(1) >= 1);
            }
        }
    }

    private static void assertColumnCount(Statement statement, String table, String[] columns, int expected)
            throws Exception {
        String placeholders = String.join(",", java.util.Collections.nCopies(columns.length, "?"));
        try (var prepared = statement.getConnection().prepareStatement(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_name = ? "
                        + "AND column_name IN (" + placeholders + ")")) {
            prepared.setString(1, table);
            for (int i = 0; i < columns.length; i++) {
                prepared.setString(i + 2, columns[i]);
            }
            try (ResultSet rs = prepared.executeQuery()) {
                rs.next();
                assertEquals(expected, rs.getInt(1));
            }
        }
    }
}
