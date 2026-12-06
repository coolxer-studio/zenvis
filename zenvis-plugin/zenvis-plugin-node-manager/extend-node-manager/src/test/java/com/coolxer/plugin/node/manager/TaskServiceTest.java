package com.coolxer.plugin.node.manager;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskCreateRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskFileView;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskTargetView;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskView;
import com.coolxer.plugin.node.manager.repository.NodeRepository;
import com.coolxer.plugin.node.manager.repository.TaskRepository;
import com.coolxer.plugin.node.manager.repository.UploadRepository;
import com.coolxer.plugin.node.manager.repository.UploadRepository.UploadPart;
import com.coolxer.plugin.node.manager.repository.UploadRepository.UploadRecord;
import com.coolxer.plugin.node.manager.service.AgentClient;
import com.coolxer.plugin.node.manager.service.AuthService;
import com.coolxer.plugin.node.manager.service.NodeCredentialService;
import com.coolxer.plugin.node.manager.service.SettingsService;
import com.coolxer.plugin.node.manager.service.TaskService;
import com.coolxer.plugin.node.manager.service.UploadService;
import com.coolxer.plugin.node.manager.util.Ed25519Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskServiceTest {

    private FakeTaskRepository repository;
    private FakeNodeRepository nodes;
    private FakeUploadRepository uploads;
    private FakeUploadService uploadService;
    private FakeAgentClient agent;
    private FakeNodeCredentialService credentials;
    private TaskService tasks;
    private final AuthService.Operator operator = new AuthService.Operator("u-1", "tester", "PAGE", true);

    @BeforeEach
    void setUp() {
        repository = new FakeTaskRepository();
        nodes = new FakeNodeRepository();
        uploads = new FakeUploadRepository();
        uploadService = new FakeUploadService();
        agent = new FakeAgentClient();
        credentials = new FakeNodeCredentialService();
        tasks = new TaskService(repository, nodes, uploads, uploadService, agent,
                new FakeSettingsService(), credentials);
    }

    @AfterEach
    void tearDown() {
        tasks.shutdown();
    }

    @Test
    void nextRunParsesValidCron() {
        assertNotNull(tasks.nextRun("0 */5 * * * ?"));
    }

    @Test
    void nextRunRejectsInvalidCron() {
        ApiException exception = assertThrows(ApiException.class, () -> tasks.nextRun("not-a-cron"));
        assertEquals(400, exception.getStatus().value());
    }

    @Test
    void createRequiresCronExpr() {
        nodes.store(node(1L));
        TaskCreateRequest request = new TaskCreateRequest("巡检", "COMMAND", "NODES",
                List.of(1L), "uptime", null, null, null, null, Map.of(), 60,
                null, null, null, null, null, true, "CRON", null, null, null, null);
        ApiException exception = assertThrows(ApiException.class, () -> tasks.create(request, operator));
        assertTrue(exception.getMessage().contains("cron_expr 不能为空"));
    }

    @Test
    void createOnceRequiresFutureTime() {
        nodes.store(node(1L));
        TaskCreateRequest request = new TaskCreateRequest("巡检", "COMMAND", "NODES",
                List.of(1L), "uptime", null, null, null, null, Map.of(), 60,
                null, null, null, null, null, true, "ONCE",
                Instant.now().minus(1, ChronoUnit.HOURS).toString(), null, null, null);
        ApiException exception = assertThrows(ApiException.class, () -> tasks.create(request, operator));
        assertTrue(exception.getMessage().contains("将来时间"));
    }

    @Test
    void createResolvesTargetsAndSchedulesNext() {
        nodes.store(node(1L));
        repository.nextId = 10L;
        TaskCreateRequest request = new TaskCreateRequest("巡检", "COMMAND", "NODES",
                List.of(1L), "uptime", null, null, null, null, Map.of(), 60,
                null, null, null, null, "0 */5 * * * ?", true, "CRON", null, null, null, null);
        TaskView created = tasks.create(request, operator);
        assertEquals(10L, created.id());
        assertTrue(repository.hasTargetCall(10L, 1L));
        assertEquals(10L, repository.lastNextRunTask);
        assertNotNull(repository.lastNextRun);
        assertEquals("DEFINITION", created.recordType());
        assertEquals("CRON", created.scheduleMode());
    }

    @Test
    void createOnceStoresScheduledTime() {
        nodes.store(node(1L));
        repository.nextId = 11L;
        String scheduled = Instant.now().plus(1, ChronoUnit.HOURS).toString();
        TaskCreateRequest request = new TaskCreateRequest("一次性巡检", "COMMAND", "NODES",
                List.of(1L), "uptime", null, null, null, null, Map.of(), 60,
                null, null, null, null, null, true, "ONCE", scheduled, null, null, null);
        TaskView created = tasks.create(request, operator);
        assertEquals("ONCE", created.scheduleMode());
        assertEquals(scheduled, created.scheduledTime());
        assertEquals("SCHEDULED", created.status());
        assertNull(repository.lastNextRunTask);
    }

    @Test
    void fileDistributionRequiresReadyFile() {
        nodes.store(node(1L));
        TaskCreateRequest request = new TaskCreateRequest("下发", "FILE_DISTRIBUTION", "NODES",
                List.of(1L), null, null, null, null, null, null, null,
                5L, "/data/a.txt", "0644", false, "0 */5 * * * ?", true, "CRON", null,
                null, null, null);
        ApiException exception = assertThrows(ApiException.class, () -> tasks.create(request, operator));
        assertTrue(exception.getMessage().contains("任务文件不存在"));
    }

    @Test
    void fileDistributionAttachesUploadedFile() {
        nodes.store(node(1L));
        repository.nextId = 12L;
        uploadService.store(file(5L));
        TaskCreateRequest request = new TaskCreateRequest("下发", "FILE_DISTRIBUTION", "NODES",
                List.of(1L), null, null, null, null, null, null, null,
                5L, "/data/a.txt", "0644", false, "0 */5 * * * ?", true, "CRON", null,
                null, null, null);
        TaskView created = tasks.create(request, operator);
        assertEquals(5L, created.fileId());
        assertEquals("uid-12", uploadService.ownerByFile.get(5L));
    }

    @Test
    void toggleRejectsRunInstance() {
        repository.store(runView(20L));
        ApiException exception = assertThrows(ApiException.class, () -> tasks.toggle(20L, operator));
        assertTrue(exception.getMessage().contains("不支持启停"));
    }

    @Test
    void toggleRejectsOnceDefinition() {
        repository.store(onceDefinition(21L));
        ApiException exception = assertThrows(ApiException.class, () -> tasks.toggle(21L, operator));
        assertTrue(exception.getMessage().contains("一次性"));
    }

    @Test
    void toggleSwitchesCronDefinition() {
        repository.store(taskDefinition(10L));
        TaskView result = tasks.toggle(10L, operator);
        assertEquals(10L, repository.lastToggledId);
        assertFalse(repository.lastToggleEnabled);
        assertFalse(result.scheduleEnabled());
        assertEquals("DISABLED", result.status());
        assertEquals(10L, repository.lastNextRunTask);
        assertNull(repository.lastNextRun);
    }

    @Test
    void runNowFailsWhenNoTargets() {
        repository.store(taskDefinition(10L));
        ApiException exception = assertThrows(ApiException.class, () -> tasks.runNow(10L, operator));
        assertTrue(exception.getMessage().contains("目标为空"));
    }

    @Test
    void runNowCreatesRunInstanceFromSnapshot() {
        nodes.store(node(1L));
        repository.store(taskDefinition(10L));
        repository.nextId = 30L;
        TaskView run = tasks.runNow(10L, operator);
        assertEquals(30L, run.id());
        assertEquals("RUN", run.recordType());
        assertEquals("MANUAL", run.triggerType());
        assertTrue(repository.hasTargetCall(30L, 1L));
    }

    @Test
    void terminalFileRunCreatesPersistedRun() {
        nodes.store(node(1L));
        uploadService.store(file(5L));
        repository.nextId = 40L;
        TaskView run = tasks.terminalFileRun(List.of(1L), 5L, "/data/a.txt", "0644", false, operator);
        assertEquals(40L, run.id());
        assertEquals("TERMINAL", run.triggerType());
        assertEquals("FILE_DISTRIBUTION", run.taskType());
        assertEquals("uid-40", uploadService.ownerByFile.get(5L));
        assertTrue(repository.hasTargetCall(40L, 1L));
    }

    @Test
    void deleteDefinitionRemovesOwnedFile() {
        repository.store(taskDefinition(10L, 5L));
        uploadService.store(file(5L));
        uploadService.ownerByFile.put(5L, "uid-10");
        tasks.delete(10L, operator);
        assertTrue(repository.deleted.contains(10L));
        assertTrue(uploadService.deleted.contains(5L));
    }

    @Test
    void deleteDefinitionRunKeepsDefinitionFile() {
        repository.store(runView(20L));
        uploadService.store(file(5L));
        uploadService.ownerByFile.put(5L, "uid-10");
        tasks.delete(20L, operator);
        assertTrue(repository.deleted.contains(20L));
        assertFalse(uploadService.deleted.contains(5L));
    }

    private static NodeView node(long id) {
        return new NodeView(id, "uid-" + id, "agent-" + id, "node-" + id, "HOST",
                "http://10.0.0." + id + ":18471", 0L, null, "ONLINE", true, false,
                null, null, "linux", "amd64", "1.0.0", null, null,
                "10.0.0." + id, List.of("10.0.0." + id), 8, 100,
                10.0, 34359738368L, 17179869184L, 50.0,
                536870912000L, 161061273600L, 30.0, List.of(), null, null, null,
                null, true);
    }

    private static UploadRecord file(long id) {
        return new UploadRecord(id, "file-" + id, "a.txt", 20L, "0644", false,
                8 * 1024 * 1024, "READY", "task-files/test/", null, "u-1", null, null);
    }

    private static TaskTargetView target(long id, long nodeId) {
        return new TaskTargetView(id, nodeId, "uid-" + nodeId, "node-" + nodeId, "PENDING",
                null, null, Map.of(), null, null, 0, null);
    }

    private static TaskView taskDefinition(long id) {
        return taskDefinition(id, null);
    }

    private static TaskView taskDefinition(long id, Long fileId) {
        return new TaskView(id, "uid-" + id, "巡检", "COMMAND", "ENABLED",
                "DEFINITION", "CRON", null, null,
                Map.of("command", "uptime", "target_type", "NODES", "target_ids", List.of(1L)),
                1, 0, 0, "u-1", null, "0 */5 * * * ?", true,
                "2026-12-05 20:00:00", null, null, null, null, fileId,
                fileId == null ? null : new TaskFileView(fileId, "file-" + fileId, "a.txt", 20L,
                        "READY", null),
                null, null, null, null, List.of(target(1L, 1L)), List.of());
    }

    private static TaskView onceDefinition(long id) {
        return new TaskView(id, "uid-" + id, "一次性", "COMMAND", "SCHEDULED",
                "DEFINITION", "ONCE", Instant.now().plus(1, ChronoUnit.HOURS).toString(), null,
                Map.of("command", "uptime", "target_type", "NODES", "target_ids", List.of(1L)),
                1, 0, 0, "u-1", null, null, true,
                null, null, null, null, null, null, null,
                null, null, null, null, List.of(target(1L, 1L)), List.of());
    }

    private static TaskView runView(long id) {
        return new TaskView(id, "uid-" + id, "巡检（执行）", "COMMAND", "SUCCESS",
                "RUN", null, null, "CRON",
                Map.of("command", "uptime"), 1, 0, 0, "u-1", null, null, false,
                null, null, null, 10L, 10L, 5L,
                new TaskFileView(5L, "file-5", "a.txt", 20L, "READY", null),
                null, null, null, null, List.of(target(1L, 1L)), List.of());
    }

    private static class FakeTaskRepository extends TaskRepository {

        private final Map<Long, TaskView> views = new LinkedHashMap<>();
        private final List<long[]> targetCalls = new ArrayList<>();
        private final List<Long> deleted = new ArrayList<>();
        private long nextId = 10;
        private Long lastNextRunTask;
        private Instant lastNextRun;
        private Long lastToggledId;
        private boolean lastToggleEnabled;

        FakeTaskRepository() {
            super(null);
        }

        void store(TaskView view) {
            views.put(view.id(), view);
        }

        boolean hasTargetCall(long taskId, long nodeId) {
            return targetCalls.stream().anyMatch(call -> call[0] == taskId && call[1] == nodeId);
        }

        @Override
        public long createDefinition(String name, String taskType, Map<String, Object> payload,
                                     String scheduleMode, Instant scheduledTime, String cronExpr,
                                     boolean enabled, String createBy, int totalTargets, Long fileId) {
            long id = nextId++;
            TaskView view = new TaskView(id, "uid-" + id, name, taskType,
                    "ONCE".equals(scheduleMode) ? "SCHEDULED" : (enabled ? "ENABLED" : "DISABLED"),
                    "DEFINITION", scheduleMode,
                    scheduledTime == null ? null : scheduledTime.toString(), null, payload,
                    totalTargets, 0, 0, createBy, null, cronExpr, enabled,
                    null, null, null, null, null, fileId,
                    fileId == null ? null : new TaskFileView(fileId, "file-" + fileId, "a.txt", 20L,
                            "READY", null),
                    null, null, null, null, List.of(), List.of());
            views.put(id, view);
            return id;
        }

        @Override
        public long createRun(String name, String taskType, Map<String, Object> payload,
                              String createBy, Long retryOfTaskId, Long definitionId, int totalTargets,
                              String triggerType, Long fileId) {
            long id = nextId++;
            TaskFileView file = fileId == null ? null : new TaskFileView(fileId, "file-" + fileId,
                    "a.txt", 20L, "READY", null);
            views.put(id, new TaskView(id, "uid-" + id, name, taskType, "PENDING", "RUN",
                    null, null, triggerType, payload, totalTargets, 0, 0, createBy,
                    retryOfTaskId, null, false, null, null, null, definitionId, definitionId,
                    fileId, file, null, null, null, null, List.of(), List.of()));
            return id;
        }

        @Override
        public void createTargets(long taskId, List<TargetSeed> targets) {
            for (TargetSeed seed : targets) {
                targetCalls.add(new long[]{taskId, seed.nodeId()});
            }
        }

        @Override
        public TaskView find(long id) {
            return views.get(id);
        }

        @Override
        public void setNextRun(long taskId, Instant nextRun) {
            lastNextRunTask = taskId;
            lastNextRun = nextRun;
        }

        @Override
        public void toggleSchedule(long taskId, boolean enabled) {
            lastToggledId = taskId;
            lastToggleEnabled = enabled;
            TaskView view = views.get(taskId);
            if (view != null) {
                views.put(taskId, copy(view, enabled ? "ENABLED" : "DISABLED",
                        enabled ? view.nextRunTime() : null, enabled));
            }
        }

        @Override
        public void markRunning(long taskId) {
            TaskView view = views.get(taskId);
            if (view != null) {
                views.put(taskId, copy(view, "RUNNING", view.nextRunTime(), view.scheduleEnabled()));
            }
        }

        @Override
        public void updateTargetRunning(long targetId) {
        }

        @Override
        public void updateTargetJob(long targetId, String agentJobId) {
        }

        @Override
        public void updateTargetProgress(long targetId, int progressPercent) {
        }

        @Override
        public void updateTarget(long targetId, String status, String error, String resultJson) {
        }

        @Override
        public void finalizeTask(long taskId) {
            TaskView view = views.get(taskId);
            if (view != null) {
                views.put(taskId, copy(view, "SUCCESS", view.nextRunTime(), view.scheduleEnabled()));
            }
        }

        @Override
        public void markLastRunStatus(long taskId, String lastRunStatus) {
        }

        @Override
        public void createEvent(long taskId, Long targetId, String eventType, String message,
                                Map<String, Object> detail) {
        }

        @Override
        public List<RetryTarget> retryTargets(long taskId) {
            return List.of();
        }

        @Override
        public long activeRunCount(long definitionId) {
            return 0;
        }

        @Override
        public void deleteRun(long runId) {
            deleted.add(runId);
            views.remove(runId);
        }

        @Override
        public void deleteDefinitionCascade(long definitionId) {
            deleted.add(definitionId);
            views.remove(definitionId);
        }

        private TaskView copy(TaskView view, String status, String nextRunTime, boolean scheduleEnabled) {
            return new TaskView(view.id(), view.taskUid(), view.name(), view.taskType(), status,
                    view.recordType(), view.scheduleMode(), view.scheduledTime(), view.triggerType(),
                    view.payload(), view.totalTargets(), view.successTargets(), view.failedTargets(),
                    view.createBy(), view.retryOfTaskId(), view.cronExpr(), scheduleEnabled,
                    nextRunTime, view.lastRunTime(), view.lastRunStatus(), view.scheduleRunOfTaskId(),
                    view.definitionId(), view.fileId(), view.file(), view.createTime(), view.startTime(),
                    view.finishTime(), view.durationMs(), view.targets(), view.events());
        }
    }

    private static class FakeNodeRepository extends NodeRepository {

        private final Map<Long, NodeView> byId = new LinkedHashMap<>();

        FakeNodeRepository() {
            super(null);
        }

        void store(NodeView node) {
            byId.put(node.id(), node);
        }

        @Override
        public NodeView find(long id) {
            return byId.get(id);
        }

        @Override
        public List<NodeView> byIds(List<Long> ids) {
            return ids.stream().map(byId::get).filter(Objects::nonNull)
                    .sorted(java.util.Comparator.comparingLong(NodeView::id)).toList();
        }

        @Override
        public List<NodeView> allEnabled() {
            return byId.values().stream().filter(NodeView::enabled).toList();
        }

        @Override
        public List<Long> groupNodeIds(long groupId) {
            return List.of();
        }

        @Override
        public List<NodeView> byTag(long tagId) {
            return List.of();
        }
    }

    private static class FakeUploadRepository extends UploadRepository {

        private final Map<Long, UploadRecord> records = new LinkedHashMap<>();

        FakeUploadRepository() {
            super(null);
        }

        @Override
        public UploadRecord find(long id) {
            return records.get(id);
        }

        @Override
        public List<UploadPart> parts(long fileId) {
            return List.of();
        }
    }

    private static class FakeUploadService extends UploadService {

        private final Map<Long, UploadRecord> files = new LinkedHashMap<>();
        private final Map<Long, String> ownerByFile = new LinkedHashMap<>();
        private final List<Long> deleted = new ArrayList<>();

        FakeUploadService() {
            super(null, null, null);
        }

        void store(UploadRecord file) {
            files.put(file.id(), file);
        }

        @Override
        public UploadRecord require(long fileId) {
            UploadRecord file = files.get(fileId);
            if (file == null) {
                throw ApiException.notFound("任务文件不存在");
            }
            String owner = ownerByFile.get(fileId);
            return new UploadRecord(file.id(), file.fileUid(), file.fileName(), file.size(), file.mode(),
                    file.overwrite(), file.chunkSize(), file.status(), file.objectPrefix(),
                    owner == null ? file.ownerTaskUid() : owner, file.createBy(), file.createTime(),
                    file.completeTime());
        }

        @Override
        public UploadRecord requireReady(long fileId) {
            return require(fileId);
        }

        @Override
        public void attach(long fileId, String ownerTaskUid) {
            require(fileId);
            ownerByFile.put(fileId, ownerTaskUid);
        }

        @Override
        public String validateMode(String value) {
            return value == null || value.isBlank() ? "0644" : value;
        }

        @Override
        public byte[] readPart(UploadPart part) {
            return new byte[0];
        }

        @Override
        public void delete(long fileId) {
            deleted.add(fileId);
        }
    }

    private static class FakeAgentClient extends AgentClient {

        FakeAgentClient() {
            super(null);
        }
    }

    private static class FakeSettingsService extends SettingsService {

        FakeSettingsService() {
            super(null);
        }

        @Override
        public int taskConcurrency() {
            return 2;
        }
    }

    private static class FakeNodeCredentialService extends NodeCredentialService {

        FakeNodeCredentialService() {
            super(null, null);
        }

        @Override
        public String keyId(long nodeId) {
            return null;
        }

        @Override
        public Ed25519Keys signer(long nodeId) {
            return null;
        }
    }
}
