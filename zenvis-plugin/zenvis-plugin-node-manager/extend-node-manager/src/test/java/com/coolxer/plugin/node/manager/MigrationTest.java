package com.coolxer.plugin.node.manager;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationTest {

    @Test
    void migrationAppliesOnEmptyDatabase() throws Exception {
        String url = "jdbc:h2:mem:nm_migration;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        String v001 = Files.readString(
                Path.of("..", "plugin-node-manager", "03_api", "migrations", "mysql",
                        "V001__init_node_manager_1_0_0.sql"));
        String v002 = Files.readString(
                Path.of("..", "plugin-node-manager", "03_api", "migrations", "mysql",
                        "V002__init_node_credential_1_0_0.sql"));
        String v003 = Files.readString(
                Path.of("..", "plugin-node-manager", "03_api", "migrations", "mysql",
                        "V003__refactor_task_schedule_drop_audit_1_2_0.sql"));
        try (Connection connection = DriverManager.getConnection(url, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute(v001);
            statement.execute(v002);
            statement.execute(v003);
            try (ResultSet rs = statement.executeQuery(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_name LIKE 't_nm_%'")) {
                rs.next();
                assertEquals(11, rs.getInt(1));
            }
            try (ResultSet rs = statement.executeQuery(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 't_nm_audit'")) {
                rs.next();
                assertEquals(0, rs.getInt(1));
            }
            try (ResultSet rs = statement.executeQuery(
                    "SELECT COLUMN_NAME FROM information_schema.columns WHERE table_name = 't_nm_task' "
                            + "AND COLUMN_NAME IN ('cron_expr','schedule_enabled','next_run_time',"
                            + "'last_run_time','last_run_status','schedule_run_of_task_id')")) {
                int found = 0;
                while (rs.next()) {
                    found++;
                }
                assertEquals(6, found);
            }
            try (ResultSet rs = statement.executeQuery(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 't_nm_audit'")) {
                rs.next();
                assertEquals(0, rs.getInt(1));
            }
            statement.execute("INSERT INTO t_nm_group (parent_id, name, sort_order) VALUES (0, 'root', 0)");
            statement.execute("INSERT INTO t_nm_tag (name, color) VALUES ('prod', '#112233')");
            statement.execute("INSERT INTO t_nm_shell_session"
                    + " (session_uid, node_id, agent_session_id, cols, terminal_rows, status)"
                    + " VALUES ('s-1', 1, 'agent-s-1', 120, 32, 'OPEN')");
            try (ResultSet rs = statement.executeQuery(
                    "SELECT COUNT(*) FROM t_nm_node WHERE status = 'ONLINE'")) {
                rs.next();
                assertEquals(0, rs.getInt(1));
            }
            try (ResultSet rs = statement.executeQuery(
                    "SELECT cols, terminal_rows AS rows FROM t_nm_shell_session WHERE session_uid = 's-1'")) {
                rs.next();
                assertEquals(120, rs.getInt(1));
                assertEquals(32, rs.getInt(2));
            }
            try (ResultSet rs = statement.executeQuery(
                    "SELECT COUNT(*) FROM information_schema.indexes WHERE index_name = 'idx_nm_node_group'")) {
                rs.next();
                assertTrue(rs.getInt(1) >= 1);
            }
            statement.execute("INSERT INTO t_nm_node_credential (node_id, key_id, seed_base64) "
                    + "VALUES (1, 'k-1', 'c2VlZA==')");
            try (ResultSet rs = statement.executeQuery(
                    "SELECT key_id, seed_base64 FROM t_nm_node_credential WHERE node_id = 1")) {
                rs.next();
                assertEquals("k-1", rs.getString(1));
                assertEquals("c2VlZA==", rs.getString(2));
            }
        }
    }
}
