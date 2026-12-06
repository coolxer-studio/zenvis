package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.GroupUpsert;
import com.coolxer.plugin.node.manager.model.ApiModels.GroupView;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GroupRepositoryTest {

    private GroupRepository repository;
    private NamedParameterJdbcTemplate jdbc;

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:nm_group_repo_" + System.nanoTime()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            Path migrations = Path.of("..", "plugin-node-manager", "03_api", "migrations", "mysql");
            statement.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTimestamp(int precision) { return java.sql.Timestamp.from(java.time.Instant.now()); }'");
            statement.execute(Files.readString(migrations.resolve("V001__init_node_manager_1_0_0.sql")));
        }
        jdbc = new NamedParameterJdbcTemplate(dataSource);
        repository = new GroupRepository(jdbc);
    }

    @Test
    void createsFlatGroupsAndReportsNodeCounts() {
        long production = repository.create(new GroupUpsert(" Production ", " primary "));
        repository.create(new GroupUpsert("Archive", null));
        insertNode("uid-1", "agent-1", production);

        GroupView created = repository.find(production);
        assertEquals("Production", created.name());
        assertEquals("primary", created.description());
        assertEquals(1L, created.nodeCount());

        List<GroupView> groups = repository.flat();
        assertEquals(List.of("Archive", "Production"), groups.stream().map(GroupView::name).toList());
        assertEquals(2L, repository.total());
    }

    @Test
    void rejectsBlankAndDuplicateNames() {
        ApiException blank = assertThrows(ApiException.class,
                () -> repository.create(new GroupUpsert("  ", null)));
        assertEquals(HttpStatus.BAD_REQUEST, blank.getStatus());

        repository.create(new GroupUpsert("Production", null));
        ApiException duplicate = assertThrows(ApiException.class,
                () -> repository.create(new GroupUpsert(" Production ", null)));
        assertEquals(HttpStatus.CONFLICT, duplicate.getStatus());
    }

    private void insertNode(String uid, String agentId, long groupId) {
        jdbc.update("INSERT INTO t_nm_node (node_uid, agent_id, name, node_type, agent_url, group_id, "
                        + "status, enabled) VALUES (:uid, :agentId, :name, 'HOST', :url, :groupId, "
                        + "'UNKNOWN', 1)",
                new MapSqlParameterSource()
                        .addValue("uid", uid)
                        .addValue("agentId", agentId)
                        .addValue("name", agentId)
                        .addValue("url", "http://" + agentId + ":18471")
                        .addValue("groupId", groupId));
    }
}
