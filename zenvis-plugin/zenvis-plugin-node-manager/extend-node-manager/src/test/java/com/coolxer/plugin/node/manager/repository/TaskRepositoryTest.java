package com.coolxer.plugin.node.manager.repository;

import com.coolxer.plugin.node.manager.model.ApiModels.TaskTargetView;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskView;
import com.coolxer.plugin.node.manager.repository.TaskRepository.ScheduleTask;
import com.coolxer.plugin.node.manager.repository.TaskRepository.TargetSeed;
import com.coolxer.plugin.node.manager.util.JsonSupport;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskRepositoryTest {

    private TaskRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:nm_task_repo_" + System.nanoTime()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            Path migrations = Path.of("..", "plugin-node-manager", "03_api", "migrations", "mysql");
            statement.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS 'java.sql.Timestamp utcTimestamp(int precision) { return java.sql.Timestamp.from(java.time.Instant.now()); }'");
            statement.execute(Files.readString(migrations.resolve("V001__init_node_manager_1_0_0.sql")));
        }
        repository = new TaskRepository(new NamedParameterJdbcTemplate(dataSource));
    }

    @Test
    void definitionsAndRunsAreSeparatedWithEvents() {
        long definitionId = repository.createDefinition("巡检", "COMMAND", payload(), "CRON",
                null, "0 */5 * * * ?", true, "u-1", 1, null);
        long runId = repository.createRun("巡检（执行）", "COMMAND", payload(), "u-1",
                null, definitionId, 1, "MANUAL", null);
        repository.createTargets(runId, List.of(new TargetSeed(1, "uid-1", "node-1")));
        repository.createEvent(runId, null, "RUN_CREATED", "执行记录已创建", Map.of("trigger", "MANUAL"));

        TaskView definition = repository.find(definitionId);
        TaskView run = repository.find(runId);

        assertEquals("DEFINITION", definition.recordType());
        assertEquals("CRON", definition.scheduleMode());
        assertTrue(definition.targets().isEmpty());
        assertEquals("RUN", run.recordType());
        assertEquals("MANUAL", run.triggerType());
        assertEquals(1, run.targets().size());
        assertEquals(1, run.events().size());
        assertEquals("RUN_CREATED", run.events().get(0).eventType());
        assertEquals(1, repository.list("DEFINITION", null, null, null, 1, 20).size());
        assertEquals(1, repository.list("RUN", null, null, null, 1, 20).size());
        assertEquals(1, repository.count("DEFINITION", null, null, null));
        assertEquals(1, repository.count("RUN", null, null, null));
    }

    @Test
    void preservesFullOutputAndProgress() {
        long runId = repository.createRun("输出", "COMMAND", payload(), "u-1", null, null,
                1, "MANUAL", null);
        repository.createTargets(runId, List.of(new TargetSeed(1, "uid-1", "node-1")));
        TaskTargetView target = repository.find(runId).targets().get(0);
        String stdout = "x".repeat(300_000);

        repository.updateTarget(target.id(), "SUCCESS", null,
                JsonSupport.write(Map.of("stdout", stdout, "exit_code", 0, "truncated", false)));

        TaskTargetView updated = repository.find(runId).targets().get(0);
        assertEquals(stdout, updated.result().get("stdout"));
        assertEquals(100, updated.progressPercent());
        assertNotNull(updated.finishedAt());
    }

    @Test
    void definitionCascadeDeletesRunsAndEvents() {
        long definitionId = repository.createDefinition("巡检", "COMMAND", payload(), "CRON",
                null, "0 */5 * * * ?", true, "u-1", 1, null);
        long runId = repository.createRun("巡检（执行）", "COMMAND", payload(), "u-1",
                null, definitionId, 1, "CRON", null);
        repository.createTargets(runId, List.of(new TargetSeed(1, "uid-1", "node-1")));
        repository.createEvent(runId, null, "RUN_CREATED", "执行记录已创建", Map.of());

        repository.deleteDefinitionCascade(definitionId);

        assertNull(repository.find(definitionId));
        assertNull(repository.find(runId));
    }

    @Test
    void runDeletionKeepsDefinition() {
        long definitionId = repository.createDefinition("巡检", "COMMAND", payload(), "CRON",
                null, "0 */5 * * * ?", true, "u-1", 1, null);
        long runId = repository.createRun("巡检（执行）", "COMMAND", payload(), "u-1",
                null, definitionId, 1, "CRON", null);
        repository.createTargets(runId, List.of(new TargetSeed(1, "uid-1", "node-1")));

        repository.deleteRun(runId);

        assertNull(repository.find(runId));
        assertNotNull(repository.find(definitionId));
    }

    @Test
    void onceScheduleBecomesDueThenCompleted() {
        Instant due = Instant.now().plus(1, ChronoUnit.HOURS);
        long definitionId = repository.createDefinition("一次性", "COMMAND", payload(), "ONCE",
                due, null, false, "u-1", 1, null);

        List<ScheduleTask> dueTasks = repository.dueSchedules(Instant.now().plus(2, ChronoUnit.HOURS));

        assertEquals(1, dueTasks.size());
        assertEquals("ONCE", dueTasks.get(0).scheduleMode());
        TaskView scheduled = repository.find(definitionId);
        assertEquals("SCHEDULED", scheduled.status());

        repository.markOnceScheduleRan(definitionId);

        TaskView completed = repository.find(definitionId);
        assertEquals("COMPLETED", completed.status());
        assertNull(completed.nextRunTime());
        assertFalse(completed.scheduleEnabled());
        assertTrue(repository.dueSchedules(Instant.now().plus(2, ChronoUnit.HOURS)).isEmpty());
    }

    private static Map<String, Object> payload() {
        return Map.of("target_type", "NODES", "target_ids", List.of(1), "command", "uptime");
    }
}
