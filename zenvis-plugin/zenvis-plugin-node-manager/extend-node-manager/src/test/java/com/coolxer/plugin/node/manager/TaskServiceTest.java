package com.coolxer.plugin.node.manager;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskCreateRequest;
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
    private FakeSettingsService settings;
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
        settings = new FakeSettingsService();
        credentials = new FakeNodeCredentialService();
        tasks = new TaskService(repository, nodes, uploads, uploadService, agent, settings, credentials);
    }

    @AfterEach
    void tearDown() {
        tasks.shutdown();
    }

    private static NodeView node(long id) {
        return new NodeView(id, "uid-" + id, "agent-" + id, "node-" + id, "HOST",
                "http://10.0.0." + id + ":18471", 0L, null, "ONLINE", true, false,
                null, null, "linux", "amd64", "1.2.0", null, null, 100,
                10.0, 50.0, 30.0, List.of(), null, null, null,
                null, true);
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
        TaskCreateRequest request = new TaskCreateRequest("巡检", "COMMAND", "NODES",
                List.of(1L), "uptime", null, null, null, null, Map.of(), 60,
                null, null, null, null, null, null);
        ApiException exception = assertThrows(ApiException.class, () -> tasks.create(request, operator));
        assertTrue(exception.getMessage().contains("cron_expr 不能为空"));
    }

    @Test
    void createRejectsInvalidCronExpr() {
        TaskCreateRequest request = new TaskCreateRequest("巡检", "COMMAND", "NODES",
                List.of(1L), "uptime", null, null, null, null, Map.of(), 60,
                null, null, null, null, "not-a-cron", true);
        ApiException exception = assertThrows(ApiException.class, () -> tasks.create(request, operator));
        assertTrue(exception.getMessage().contains("cron_expr 不合法"));
    }

    @Test
    void createResolvesTargetsAndSchedulesNext() {
        nodes.store(node(1L));
        repository.store(taskDefinition(10L));
        TaskCreateRequest request = new TaskCreateRequest("巡检", "COMMAND", "NODES",
                List.of(1L), "uptime", null, null, null, null, Map.of(), 60,
                null, null, null, null, "0 */5 * * * ?", true);
        TaskView created = tasks.create(request, operator);
        assertEquals(10L, created.id());
        assertTrue(repository.hasTargetCall(10L, 1L));
        assertEquals(10L, repository.lastNextRunTask);
        assertNotNull(repository.lastNextRun);
    }

    @Test
    void toggleRejectsRunInstance() {
        repository.store(runView(20L));
        ApiException exception = assertThrows(ApiException.class, () -> tasks.toggle(20L, operator));
        assertTrue(exception.getMessage().contains("不支持启停"));
    }

    @Test
    void toggleSwitchesDefinition() {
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
        repository.store(runView(30L));
        TaskView run = tasks.runNow(10L, operator);
        assertEquals(30L, run.id());
        assertTrue(repository.hasTargetCall(30L, 1L));
        assertTrue(repository.runs.contains(30L));
    }

    @Test
    void fileRunRejectsMissingUpload() {
        ApiException exception = assertThrows(ApiException.class,
                () -> tasks.fileRun(node(1L), 99L, "/data/znm-files/a.tar.gz", "0644", false));
        assertTrue(exception.getMessage().contains("文件暂存记录不存在"));
    }

    @Test
    void fileRunPushesPartsInOrder() {
        UploadRecord record = new UploadRecord(5L, "up-5", "a.tar.gz", 20L, "0644", false,
                8 * 1024 * 1024, "COMPLETED", "prefix", "u-1", null, null);
        UploadPart part = new UploadPart(1L, 1, 0L, 20L,
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", "obj-1", null);
        byte[] content = new byte[20];
        uploads.store(record);
        uploads.storeParts(5L, List.of(part));
        uploadService.storePart(part, content);

        Map<String, Object> result = tasks.fileRun(node(1L), 5L, "/data/znm-files/a.tar.gz", "0644", false);
        assertEquals(20L, result.get("bytes"));
        assertEquals("/data/znm-files/a.tar.gz", result.get("destination"));
        assertEquals(1, agent.initUploadCount);
        assertEquals(1, agent.uploadChunkCount);
        assertEquals(1, agent.completeUploadCount);
        assertEquals("agent-up-1", agent.completeUploads.get(0));
        assertTrue(agent.uploadChunks.get(0).startsWith("agent-up-1|0|20|"));
    }

    @Test
    void fileRunRejectsBlankTargetPath() {
        ApiException exception = assertThrows(ApiException.class,
                () -> tasks.fileRun(node(1L), 5L, "  ", "0644", false));
        assertTrue(exception.getMessage().contains("target_path 不能为空"));
        assertEquals(0, agent.initUploadCount);
    }

    private static TaskTargetView target(long nodeId) {
        return new TaskTargetView(1L, nodeId, "uid-" + nodeId, "node-" + nodeId, "PENDING",
                null, null, null, null, null);
    }

    private static TaskView taskDefinition(long id) {
        return new TaskView(id, "uid-" + id, "巡检", "COMMAND", "ENABLED",
                Map.of("command", "uptime", "target_type", "NODES", "target_ids", List.of(1L)),
                1, 0, 0, "u-1", null, "0 */5 * * * ?", true,
                "2026-12-05 20:00:00", null, null, null, null, null, null,
                List.of(target(1L)));
    }

    private static TaskView runView(long id) {
        return new TaskView(id, "uid-" + id, "巡检（执行）", "COMMAND", "PENDING",
                Map.of("command", "uptime"), 1, 0, 0, "u-1", null, null, false,
                null, null, null, 10L, null, null, null,
                List.of(target(1L)));
    }

    private static class FakeTaskRepository extends TaskRepository {

        private final Map<Long, TaskView> views = new LinkedHashMap<>();
        private final List<Long> schedules = new ArrayList<>();
        private final List<Long> runs = new ArrayList<>();
        private final List<long[]> targetCalls = new ArrayList<>();
        private long scheduleId = 10;
        private long runId = 30;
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
        public long createSchedule(String name, String taskType, Map<String, Object> payload,
                                   String cronExpr, boolean enabled, String createBy, int totalTargets) {
            long id = scheduleId++;
            schedules.add(id);
            return id;
        }

        @Override
        public long createRun(String name, String taskType, Map<String, Object> payload,
                              String createBy, Long retryOfTaskId, Long scheduleRunOf, int totalTargets) {
            long id = runId++;
            runs.add(id);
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
                views.put(taskId, new TaskView(view.id(), view.taskUid(), view.name(), view.taskType(),
                        enabled ? "ENABLED" : "DISABLED", view.payload(), view.totalTargets(),
                        view.successTargets(), view.failedTargets(), view.createBy(), view.retryOfTaskId(),
                        view.cronExpr(), enabled, enabled ? view.nextRunTime() : null, view.lastRunTime(),
                        view.lastRunStatus(), view.scheduleRunOfTaskId(), view.createTime(), view.startTime(),
                        view.finishTime(), view.targets()));
            }
        }

        @Override
        public void markRunning(long taskId) {
        }

        @Override
        public void updateTargetRunning(long targetId) {
        }

        @Override
        public void updateTargetJob(long targetId, String agentJobId) {
        }

        @Override
        public void updateTarget(long targetId, String status, String error, String resultJson) {
        }

        @Override
        public void finalizeTask(long taskId) {
        }

        @Override
        public void markLastRunStatus(long taskId, String lastRunStatus) {
        }

        @Override
        public List<RetryTarget> retryTargets(long taskId) {
            return List.of();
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
        private final Map<Long, List<UploadPart>> partLists = new LinkedHashMap<>();

        FakeUploadRepository() {
            super(null);
        }

        void store(UploadRecord record) {
            records.put(record.id(), record);
        }

        void storeParts(long uploadId, List<UploadPart> parts) {
            partLists.put(uploadId, parts);
        }

        @Override
        public UploadRecord find(long id) {
            return records.get(id);
        }

        @Override
        public List<UploadPart> parts(long uploadId) {
            return partLists.getOrDefault(uploadId, List.of());
        }
    }

    private static class FakeUploadService extends UploadService {

        private final Map<Long, byte[]> partContent = new LinkedHashMap<>();

        FakeUploadService() {
            super(null, null, null);
        }

        void storePart(UploadPart part, byte[] content) {
            partContent.put(part.id(), content);
        }

        @Override
        public byte[] readPart(UploadPart part) {
            return partContent.get(part.id());
        }
    }

    private static class FakeAgentClient extends AgentClient {

        private final List<String> initUploads = new ArrayList<>();
        private final List<String> uploadChunks = new ArrayList<>();
        private final List<String> completeUploads = new ArrayList<>();
        private int initUploadCount;
        private int uploadChunkCount;
        private int completeUploadCount;

        FakeAgentClient() {
            super(null);
        }

        @Override
        public Map<String, Object> initUpload(NodeView node, String path, long size, String mode,
                                              boolean overwrite) {
            initUploadCount++;
            initUploads.add(path + "|" + size + "|" + mode + "|" + overwrite);
            return Map.of("upload_id", "agent-up-1");
        }

        @Override
        public Map<String, Object> uploadChunk(NodeView node, String uploadId, long offset, byte[] chunk,
                                               String sha256) {
            uploadChunkCount++;
            uploadChunks.add(uploadId + "|" + offset + "|" + chunk.length + "|" + sha256);
            return Map.of();
        }

        @Override
        public Map<String, Object> completeUpload(NodeView node, String uploadId) {
            completeUploadCount++;
            completeUploads.add(uploadId);
            return Map.of();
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
