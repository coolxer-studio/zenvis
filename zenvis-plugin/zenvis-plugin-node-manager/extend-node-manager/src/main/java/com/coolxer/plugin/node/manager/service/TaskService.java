package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.api.PageData;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskCreateRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskTargetView;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskView;
import com.coolxer.plugin.node.manager.repository.NodeRepository;
import com.coolxer.plugin.node.manager.repository.TaskRepository;
import com.coolxer.plugin.node.manager.repository.UploadRepository.UploadPart;
import com.coolxer.plugin.node.manager.repository.UploadRepository.UploadRecord;
import com.coolxer.plugin.node.manager.repository.UploadRepository;
import com.coolxer.plugin.node.manager.util.JsonSupport;
import com.coolxer.plugin.node.manager.util.TimeSupport;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class TaskService {

    private static final Logger LOG = LoggerFactory.getLogger(TaskService.class);
    private static final Set<String> TERMINAL_JOB = Set.of("SUCCESS", "FAILED", "TIMEOUT", "CANCELED");
    private static final Set<String> TERMINAL_TARGET = Set.of("SUCCESS", "FAILED", "TIMEOUT", "CANCELED", "SKIPPED");
    private static final Set<String> ACTIVE_RUN = Set.of("PENDING", "RUNNING");

    private final TaskRepository repository;
    private final NodeRepository nodes;
    private final UploadRepository uploads;
    private final UploadService uploadService;
    private final AgentClient agent;
    private final SettingsService settings;
    private final NodeCredentialService credentials;
    private final ExecutorService executor;

    public TaskService(TaskRepository repository, NodeRepository nodes, UploadRepository uploads,
                       UploadService uploadService, AgentClient agent, SettingsService settings,
                       NodeCredentialService credentials) {
        this.repository = repository;
        this.nodes = nodes;
        this.uploads = uploads;
        this.uploadService = uploadService;
        this.agent = agent;
        this.settings = settings;
        this.credentials = credentials;
        AtomicInteger counter = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(Math.max(1, settings.taskConcurrency()), runnable -> {
            Thread thread = new Thread(runnable, "znm-task-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    public TaskView create(TaskCreateRequest request, AuthService.Operator operator) {
        validate(request);
        String taskType = request.taskType().toUpperCase();
        String scheduleMode = scheduleMode(request);
        boolean once = "ONCE".equals(scheduleMode);
        boolean enabled = !once && (request.scheduleEnabled() == null || request.scheduleEnabled());
        Instant scheduledTime = once ? TimeSupport.parse(request.scheduledTime()) : null;
        String cron = "CRON".equals(scheduleMode) ? request.cronExpr().trim() : null;
        TargetSelection selection = targetSelection(request);
        Map<String, Object> payload = payload(request, taskType, selection);
        List<NodeView> targets = resolveTargets(request);
        Long fileId = resolveFileId(request, taskType);
        String name = request.name() == null || request.name().isBlank()
                ? "任务 " + LocalDateTime.now()
                : request.name().trim();
        long id = repository.createDefinition(name, taskType, payload, scheduleMode, scheduledTime, cron,
                enabled, operator.id(), targets.size(), fileId);
        repository.createTargets(id, targets.stream()
                .map(node -> new TaskRepository.TargetSeed(node.id(), node.nodeUid(), node.name()))
                .toList());
        try {
            TaskView created = repository.find(id);
            if (fileId != null && created != null) {
                uploadService.attach(fileId, created.taskUid());
            }
            if (enabled) {
                scheduleNext(id, cron);
            }
            return repository.find(id);
        } catch (RuntimeException exception) {
            repository.deleteDefinitionCascade(id);
            throw exception;
        }
    }

    public TaskView toggle(long taskId, AuthService.Operator operator) {
        TaskView task = detail(taskId);
        if (isRun(task)) {
            throw ApiException.badRequest("执行记录不支持启停");
        }
        if (!"CRON".equals(task.scheduleMode())) {
            throw ApiException.badRequest("一次性定时任务不支持启停，请删除后重新创建");
        }
        boolean enabled = !task.scheduleEnabled();
        repository.toggleSchedule(taskId, enabled);
        if (enabled) {
            scheduleNext(taskId, task.cronExpr());
        } else {
            repository.setNextRun(taskId, null);
        }
        return repository.find(taskId);
    }

    public TaskView runNow(long taskId, AuthService.Operator operator) {
        TaskView definition = detail(taskId);
        if (isRun(definition)) {
            throw ApiException.badRequest("执行记录不能再次立即执行，请在任务定义上操作");
        }
        List<NodeView> targets = targetsOfDefinition(definition);
        if (targets.isEmpty()) {
            throw ApiException.badRequest("任务目标为空，请重新创建任务");
        }
        long runId = createRun(definition, targets, "MANUAL", null, operator);
        submit(runId);
        return repository.find(runId);
    }

    public TaskView runFromSchedule(TaskRepository.ScheduleTask definition, AuthService.Operator operator) {
        List<NodeView> targets = resolveFromPayload(definition.payload());
        if (targets.isEmpty()) {
            repository.markLastRunStatus(definition.id(), "SKIPPED");
            LOG.warn("定时任务目标为空，跳过执行 task={}", definition.id());
            return null;
        }
        long runId = repository.createRun(definition.name() + "（" + LocalDateTime.now() + "）",
                definition.taskType(), definition.payload(), operator.id(), null, definition.id(),
                targets.size(), definition.scheduleMode(), definition.fileId());
        repository.createTargets(runId, targets.stream()
                .map(node -> new TaskRepository.TargetSeed(node.id(), node.nodeUid(), node.name()))
                .toList());
        event(runId, null, "RUN_CREATED", "定时任务触发", Map.of(
                "trigger_type", definition.scheduleMode(),
                "definition_id", definition.id()));
        submit(runId);
        repository.markLastRunStatus(definition.id(), "RUNNING");
        return repository.find(runId);
    }

    public TaskView retry(long taskId, AuthService.Operator operator) {
        TaskView source = detail(taskId);
        if (!isRun(source)) {
            throw ApiException.badRequest("只有执行记录可以重试");
        }
        List<TaskRepository.RetryTarget> retryTargets = repository.retryTargets(taskId);
        if (retryTargets.isEmpty()) {
            throw ApiException.badRequest("没有可重试的失败目标");
        }
        String name = source.name().endsWith("（重试）") ? source.name() : source.name() + "（重试）";
        long id = repository.createRun(name, source.taskType(), source.payload(), operator.id(), taskId,
                source.definitionId(), retryTargets.size(), "RETRY", source.fileId());
        repository.createTargets(id, retryTargets.stream()
                .map(target -> new TaskRepository.TargetSeed(target.nodeId(), target.nodeUid(), target.nodeName()))
                .toList());
        event(id, null, "RUN_CREATED", "失败目标重试", Map.of("source_run_id", taskId));
        submit(id);
        return repository.find(id);
    }

    public TaskView terminalFileRun(List<Long> nodeIds, long fileId, String targetPath,
                                    String mode, boolean overwrite, AuthService.Operator operator) {
        if (nodeIds == null || nodeIds.isEmpty()) {
            throw ApiException.badRequest("node_ids 不能为空");
        }
        if (targetPath == null || targetPath.isBlank()) {
            throw ApiException.badRequest("target_path 不能为空");
        }
        UploadRecord file = uploadService.requireReady(fileId);
        List<NodeView> targets = resolveFromPayload(Map.of("target_type", "NODES", "target_ids", nodeIds));
        if (targets.isEmpty()) {
            throw ApiException.badRequest("目标节点不存在或已停用");
        }
        String fileMode = uploadService.validateMode(mode);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("target_type", "NODES");
        payload.put("target_ids", new ArrayList<>(nodeIds));
        payload.put("file_id", file.id());
        payload.put("target_path", targetPath.trim());
        payload.put("file_mode", fileMode);
        payload.put("overwrite", overwrite);
        String name = "终端文件下发 - " + file.fileName() + "（" + LocalDateTime.now() + "）";
        long runId = repository.createRun(name, "FILE_DISTRIBUTION", payload, operator.id(),
                null, null, targets.size(), "TERMINAL", file.id());
        repository.createTargets(runId, targets.stream()
                .map(node -> new TaskRepository.TargetSeed(node.id(), node.nodeUid(), node.name()))
                .toList());
        TaskView run = repository.find(runId);
        uploadService.attach(file.id(), run.taskUid());
        event(runId, null, "RUN_CREATED", "终端文件下发", Map.of(
                "file_id", file.id(),
                "file_name", file.fileName(),
                "file_size", file.size()));
        execute(runId);
        return repository.find(runId);
    }

    public PageData<TaskView> listDefinitions(String status, String type, String keyword, int page, int perPage) {
        return list("DEFINITION", status, type, keyword, page, perPage);
    }

    public PageData<TaskView> listRuns(String status, String type, String keyword, int page, int perPage) {
        return list("RUN", status, type, keyword, page, perPage);
    }

    private PageData<TaskView> list(String recordType, String status, String type, String keyword,
                                    int page, int perPage) {
        return new PageData<>(repository.list(recordType, status, type, keyword, page, perPage),
                repository.count(recordType, status, type, keyword),
                Math.max(1, page), Math.max(1, Math.min(200, perPage)));
    }

    public TaskView detail(long id) {
        TaskView task = repository.find(id);
        if (task == null) {
            throw ApiException.notFound("任务不存在");
        }
        return task;
    }

    public void cancel(long taskId, AuthService.Operator operator) {
        TaskView task = detail(taskId);
        if (!isRun(task)) {
            throw ApiException.badRequest("任务定义不能取消；执行记录可在运行中取消");
        }
        if (!ACTIVE_RUN.contains(task.status())) {
            throw ApiException.badRequest("当前执行记录已结束，无需取消");
        }
        event(taskId, null, "RUN_CANCEL_REQUESTED", "用户请求取消任务", Map.of());
        repository.cancelTask(taskId);
        for (TaskTargetView target : task.targets()) {
            if (!TERMINAL_TARGET.contains(target.status()) && target.agentJobId() != null) {
                NodeView node = nodes.find(target.nodeId());
                if (node != null) {
                    try {
                        agent.cancelJob(node, target.agentJobId());
                    } catch (Exception exception) {
                        LOG.warn("取消 Agent 任务失败 node={} job={}: {}", node.id(), target.agentJobId(),
                                exception.getMessage());
                    }
                }
            }
            if (!TERMINAL_TARGET.contains(target.status())) {
                repository.updateTarget(target.id(), "CANCELED", "任务已取消", JsonSupport.write(Map.of()));
                event(taskId, target.id(), "TARGET_FINISHED", "目标已取消", Map.of("status", "CANCELED"));
            }
        }
        repository.finalizeTask(taskId);
        event(taskId, null, "RUN_FINISHED", "任务已取消", Map.of("status", "CANCELED"));
    }

    public void delete(long taskId, AuthService.Operator operator) {
        TaskView task = detail(taskId);
        if (!isRun(task)) {
            long active = repository.activeRunCount(taskId);
            if (active > 0) {
                throw ApiException.conflict("任务存在运行中的执行记录，请先取消后再删除");
            }
        } else if (ACTIVE_RUN.contains(task.status())) {
            throw ApiException.conflict("执行记录仍在运行，请先取消后再删除");
        }
        Long fileId = task.fileId();
        String fileOwner = null;
        if (fileId != null) {
            fileOwner = uploadService.require(fileId).ownerTaskUid();
        }
        if (isRun(task)) {
            repository.deleteRun(taskId);
        } else {
            repository.deleteDefinitionCascade(taskId);
        }
        if (fileId != null && task.taskUid().equals(fileOwner)) {
            uploadService.delete(fileId);
        }
    }

    public void scheduleNext(long taskId, String cronExpr) {
        repository.setNextRun(taskId, nextRun(cronExpr));
    }

    public Instant nextRun(String cronExpr) {
        CronExpression cron;
        try {
            cron = CronExpression.parse(cronExpr);
        } catch (IllegalArgumentException exception) {
            throw ApiException.badRequest("cron_expr 不合法：" + exception.getMessage());
        }
        LocalDateTime next = cron.next(LocalDateTime.now());
        if (next == null) {
            return null;
        }
        return next.atZone(ZoneId.systemDefault()).toInstant();
    }

    private long createRun(TaskView definition, List<NodeView> targets, String trigger,
                           Long retryOf, AuthService.Operator operator) {
        long runId = repository.createRun(definition.name() + "（" + LocalDateTime.now() + "）",
                definition.taskType(), definition.payload(), operator.id(), retryOf, definition.id(),
                targets.size(), trigger, definition.fileId());
        repository.createTargets(runId, targets.stream()
                .map(node -> new TaskRepository.TargetSeed(node.id(), node.nodeUid(), node.name()))
                .toList());
        event(runId, null, "RUN_CREATED", "执行记录已创建", Map.of("trigger_type", trigger));
        return runId;
    }

    private void submit(long taskId) {
        executor.submit(() -> {
            try {
                execute(taskId);
            } catch (Exception exception) {
                LOG.error("任务执行失败 task={}", taskId, exception);
                repository.finalizeTask(taskId);
            }
        });
    }

    private void execute(long taskId) {
        TaskView task = repository.find(taskId);
        if (task == null) {
            return;
        }
        repository.markRunning(taskId);
        event(taskId, null, "RUN_STARTED", "任务开始执行", Map.of("total_targets", task.totalTargets()));
        for (TaskTargetView target : task.targets()) {
            TaskView current = repository.find(taskId);
            if (current != null && "CANCELED".equals(current.status())) {
                if (!TERMINAL_TARGET.contains(target.status())) {
                    repository.updateTarget(target.id(), "CANCELED", "任务已取消", JsonSupport.write(Map.of()));
                    event(taskId, target.id(), "TARGET_FINISHED", "目标已取消", Map.of("status", "CANCELED"));
                }
                continue;
            }
            if (TERMINAL_TARGET.contains(target.status())) {
                continue;
            }
            NodeView node = nodes.find(target.nodeId());
            if (node == null || !node.enabled()) {
                repository.updateTarget(target.id(), "SKIPPED", "节点不存在或已停用", JsonSupport.write(Map.of()));
                event(taskId, target.id(), "TARGET_SKIPPED", "节点不存在或已停用", Map.of());
                continue;
            }
            if (credentials.keyId(node.id()) == null) {
                String error = "节点未配置签名密钥：请在节点详情生成密钥，并把公钥/Key ID 填入 Agent 的 "
                        + "platform_public_keys";
                repository.updateTarget(target.id(), "SKIPPED", error, JsonSupport.write(Map.of()));
                event(taskId, target.id(), "TARGET_SKIPPED", error, Map.of());
                continue;
            }
            try {
                executeTarget(task, target, node);
            } catch (AgentClientException exception) {
                String status = exception.timeout() ? "TIMEOUT" : "FAILED";
                repository.updateTarget(target.id(), status, exception.getMessage(), JsonSupport.write(Map.of()));
                event(taskId, target.id(), "TARGET_FINISHED", exception.getMessage(),
                        Map.of("status", status));
            } catch (Exception exception) {
                LOG.warn("目标执行异常 task={} node={}: {}", taskId, node.id(), exception.getMessage());
                repository.updateTarget(target.id(), "FAILED", safeError(exception.getMessage()),
                        JsonSupport.write(Map.of()));
                event(taskId, target.id(), "TARGET_FINISHED", safeError(exception.getMessage()),
                        Map.of("status", "FAILED"));
            }
        }
        repository.finalizeTask(taskId);
        TaskView run = repository.find(taskId);
        event(taskId, null, "RUN_FINISHED", "任务执行结束",
                Map.of("status", run == null ? "FAILED" : run.status()));
        if (task.definitionId() != null) {
            repository.markLastRunStatus(task.definitionId(), run == null ? "FAILED" : run.status());
        }
    }

    private void executeTarget(TaskView task, TaskTargetView target, NodeView node) {
        repository.updateTargetRunning(target.id());
        event(task.id(), target.id(), "TARGET_STARTED", "开始处理节点", Map.of("node_name", node.name()));
        if ("FILE_DISTRIBUTION".equals(task.taskType())) {
            executeFileTarget(task, target, node);
            return;
        }
        Map<String, Object> payload = task.payload();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("kind", "SCRIPT".equals(task.taskType()) ? "script" : "command");
        body.put("command", payload.get("command"));
        body.put("script_content", payload.get("script_content"));
        body.put("interpreter", payload.get("interpreter"));
        body.put("args", payload.getOrDefault("args", List.of()));
        body.put("cwd", payload.get("cwd"));
        body.put("env", payload.getOrDefault("env", Map.of()));
        int timeout = (int) number(payload.get("timeout_seconds"), 300);
        body.put("timeout_seconds", timeout);
        Map<String, Object> created = agent.createJob(node, body);
        String jobId = string(created.get("job_id"));
        if (jobId.isBlank()) {
            throw new AgentClientException("Agent 未返回 job_id", false);
        }
        repository.updateTargetJob(target.id(), jobId);
        event(task.id(), target.id(), "AGENT_JOB_CREATED", "Agent 作业已创建", Map.of("job_id", jobId));
        boolean startedReported = false;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeout + 60L);
        while (System.nanoTime() < deadline) {
            sleep(1000);
            TaskView current = repository.find(task.id());
            if (current == null || "CANCELED".equals(current.status())) {
                try {
                    agent.cancelJob(node, jobId);
                } catch (Exception ignored) {
                    // Best effort.
                }
                repository.updateTarget(target.id(), "CANCELED", "任务已取消", JsonSupport.write(Map.of()));
                event(task.id(), target.id(), "TARGET_FINISHED", "目标已取消", Map.of("status", "CANCELED"));
                return;
            }
            Map<String, Object> job = agent.job(node, jobId);
            String status = string(job.get("status"));
            if ("RUNNING".equals(status) && !startedReported) {
                startedReported = true;
                event(task.id(), target.id(), "AGENT_JOB_RUNNING", "Agent 作业开始执行",
                        Map.of("job_id", jobId));
            }
            if (!TERMINAL_JOB.contains(status)) {
                continue;
            }
            String mapped = switch (status) {
                case "SUCCESS" -> "SUCCESS";
                case "TIMEOUT" -> "TIMEOUT";
                case "CANCELED" -> "CANCELED";
                default -> "FAILED";
            };
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("agent_status", status);
            result.put("exit_code", job.get("exit_code"));
            result.put("stdout", job.get("stdout"));
            result.put("stderr", job.get("stderr"));
            result.put("truncated", job.get("truncated"));
            result.put("error", job.get("error"));
            result.put("agent_created_at", job.get("created_at"));
            result.put("agent_started_at", job.get("started_at"));
            result.put("agent_finished_at", job.get("finished_at"));
            repository.updateTarget(target.id(), mapped, string(job.get("error")), JsonSupport.write(result));
            event(task.id(), target.id(), "TARGET_FINISHED", "Agent 作业执行结束", detail(
                    "status", mapped,
                    "exit_code", job.get("exit_code"),
                    "truncated", job.get("truncated")));
            return;
        }
        try {
            agent.cancelJob(node, jobId);
        } catch (Exception ignored) {
            // Best effort.
        }
        repository.updateTarget(target.id(), "TIMEOUT", "平台等待 Agent 任务超时",
                JsonSupport.write(Map.of("error", "平台等待 Agent 任务超时")));
        event(task.id(), target.id(), "TARGET_FINISHED", "平台等待 Agent 任务超时",
                Map.of("status", "TIMEOUT"));
    }

    private void executeFileTarget(TaskView task, TaskTargetView target, NodeView node) {
        Long fileId = task.fileId();
        if (fileId == null) {
            throw new AgentClientException("任务未关联文件", false);
        }
        UploadRecord file = uploadService.requireReady(fileId);
        String targetPath = string(task.payload().get("target_path"));
        String mode = uploadService.validateMode(string(task.payload().get("file_mode")));
        boolean overwrite = Boolean.TRUE.equals(task.payload().get("overwrite"));
        event(task.id(), target.id(), "FILE_UPLOAD_STARTED", "开始向 Agent 下发文件", Map.of(
                "file_id", file.id(),
                "file_name", file.fileName(),
                "file_size", file.size(),
                "target_path", targetPath));
        Map<String, Object> initiated = agent.initUpload(node, targetPath, file.size(), mode, overwrite);
        String agentUploadId = string(initiated.get("upload_id"));
        if (agentUploadId.isBlank()) {
            throw new AgentClientException("Agent 未返回 upload_id", false);
        }
        long offset = 0;
        List<UploadPart> parts = uploads.parts(fileId);
        for (UploadPart part : parts) {
            byte[] content = uploadService.readPart(part);
            if (content == null) {
                throw new AgentClientException("任务文件分块不可读取", false);
            }
            agent.uploadChunk(node, agentUploadId, offset, content, part.sha256());
            offset += content.length;
            repository.updateTargetProgress(target.id(),
                    file.size() == 0 ? 100 : (int) Math.min(99, offset * 100 / file.size()));
        }
        if (offset != file.size()) {
            throw new AgentClientException("任务文件分块总大小与文件大小不一致", false);
        }
        agent.completeUpload(node, agentUploadId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("file_id", file.id());
        result.put("file_name", file.fileName());
        result.put("file_size", file.size());
        result.put("bytes", offset);
        result.put("destination", targetPath);
        result.put("mode", mode);
        result.put("overwrite", overwrite);
        result.put("agent_upload_id", agentUploadId);
        repository.updateTarget(target.id(), "SUCCESS", null, JsonSupport.write(result));
        event(task.id(), target.id(), "FILE_UPLOAD_COMPLETED", "文件下发完成", Map.of(
                "bytes", offset,
                "destination", targetPath));
        event(task.id(), target.id(), "TARGET_FINISHED", "目标文件下发完成",
                Map.of("status", "SUCCESS", "bytes", offset));
    }

    private Map<String, Object> payload(TaskCreateRequest request, String taskType,
                                        TargetSelection selection) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("target_type", selection.type());
        payload.put("target_ids", selection.ids());
        if ("COMMAND".equals(taskType) || "SCRIPT".equals(taskType)) {
            payload.put("command", request.command());
            payload.put("script_content", request.scriptContent());
            payload.put("interpreter", request.interpreter());
            payload.put("args", request.args() == null ? List.of() : request.args());
            payload.put("cwd", request.cwd());
            payload.put("env", request.env() == null ? Map.of() : request.env());
            payload.put("timeout_seconds", request.timeoutSeconds() == null ? 300 : request.timeoutSeconds());
        } else {
            payload.put("file_id", request.fileId());
            payload.put("target_path", request.targetPath().trim());
            payload.put("file_mode", uploadService.validateMode(request.fileMode()));
            payload.put("overwrite", request.overwrite() != null && request.overwrite());
        }
        return payload;
    }

    private Long resolveFileId(TaskCreateRequest request, String taskType) {
        if (!"FILE_DISTRIBUTION".equals(taskType)) {
            return null;
        }
        uploadService.requireReady(request.fileId());
        return request.fileId();
    }

    private List<NodeView> resolveTargets(TaskCreateRequest request) {
        TargetSelection selection = targetSelection(request);
        validateTargetType(selection.type());
        List<NodeView> targets = resolveFromPayload(Map.of("target_type", selection.type(),
                "target_ids", selection.ids()));
        if (targets.isEmpty() && !"ALL".equals(selection.type())) {
            throw ApiException.badRequest("任务目标不能为空");
        }
        return targets;
    }

    private List<NodeView> resolveFromPayload(Map<String, Object> payload) {
        String targetType = string(payload.getOrDefault("target_type", "NODES")).toUpperCase();
        List<Object> rawIds = rawList(payload.get("target_ids"));
        List<Long> ids = rawIds.stream()
                .map(value -> value instanceof Number number ? number.longValue()
                        : Long.parseLong(String.valueOf(value)))
                .toList();
        Set<Long> nodeIds = new LinkedHashSet<>();
        switch (targetType) {
            case "NODES" -> nodeIds.addAll(ids);
            case "GROUP" -> ids.forEach(groupId -> nodeIds.addAll(nodes.groupNodeIds(groupId)));
            case "TAG" -> ids.forEach(tagId -> nodes.byTag(tagId).forEach(node -> nodeIds.add(node.id())));
            case "ALL" -> nodes.allEnabled().forEach(node -> nodeIds.add(node.id()));
            default -> throw ApiException.badRequest("target_type 必须是 NODES/GROUP/TAG/ALL");
        }
        List<NodeView> result = new ArrayList<>(nodes.byIds(new ArrayList<>(nodeIds)));
        result.sort(java.util.Comparator.comparingLong(NodeView::id));
        return result;
    }

    private List<NodeView> targetsOfDefinition(TaskView definition) {
        List<NodeView> result = new ArrayList<>();
        for (TaskTargetView target : definition.targets()) {
            NodeView node = nodes.find(target.nodeId());
            if (node != null && node.enabled()) {
                result.add(node);
            }
        }
        return result;
    }

    private void validate(TaskCreateRequest request) {
        if (request == null) {
            throw ApiException.badRequest("请求不能为空");
        }
        String type = request.taskType() == null ? "" : request.taskType().toUpperCase();
        switch (type) {
            case "COMMAND" -> {
                if (request.command() == null || request.command().isBlank()) {
                    throw ApiException.badRequest("command 不能为空");
                }
            }
            case "SCRIPT" -> {
                if (request.scriptContent() == null || request.scriptContent().isBlank()) {
                    throw ApiException.badRequest("script_content 不能为空");
                }
            }
            case "FILE_DISTRIBUTION" -> {
                if (request.fileId() == null || request.fileId() <= 0) {
                    throw ApiException.badRequest("file_id 不能为空");
                }
                if (request.targetPath() == null || request.targetPath().isBlank()) {
                    throw ApiException.badRequest("target_path 不能为空");
                }
                uploadService.validateMode(request.fileMode());
            }
            default -> throw ApiException.badRequest("task_type 必须是 COMMAND/SCRIPT/FILE_DISTRIBUTION");
        }
        String mode = scheduleMode(request);
        if ("CRON".equals(mode)) {
            if (request.cronExpr() == null || request.cronExpr().isBlank()) {
                throw ApiException.badRequest("cron_expr 不能为空（周期任务必填）");
            }
            nextRun(request.cronExpr());
        } else {
            Instant scheduled = TimeSupport.parse(request.scheduledTime());
            if (scheduled == null) {
                throw ApiException.badRequest("scheduled_time 不能为空（定时任务必填）");
            }
            if (!scheduled.isAfter(Instant.now())) {
                throw ApiException.badRequest("scheduled_time 必须是将来时间");
            }
        }
        validateTargetType(targetSelection(request).type());
    }

    private TargetSelection targetSelection(TaskCreateRequest request) {
        String type = request.targetType() == null ? "" : request.targetType().trim().toUpperCase();
        if (type.isBlank()) {
            if (request.groupId() != null) {
                type = "GROUP";
            } else if (request.tagIds() != null && !request.tagIds().isEmpty()) {
                type = "TAG";
            } else {
                type = "NODES";
            }
        }
        List<Long> ids = request.targetIds() == null ? List.of() : request.targetIds();
        if (ids.isEmpty()) {
            ids = switch (type) {
                case "NODES" -> request.nodeIds() == null ? List.of() : request.nodeIds();
                case "GROUP" -> request.groupId() == null ? List.of() : List.of(request.groupId());
                case "TAG" -> request.tagIds() == null ? List.of() : request.tagIds();
                default -> List.of();
            };
        }
        return new TargetSelection(type, new ArrayList<>(ids));
    }

    private String scheduleMode(TaskCreateRequest request) {
        String mode = request.scheduleMode() == null ? "" : request.scheduleMode().trim().toUpperCase();
        if (mode.isBlank()) {
            mode = request.cronExpr() != null && !request.cronExpr().isBlank() ? "CRON" : "ONCE";
        }
        if (!"CRON".equals(mode) && !"ONCE".equals(mode)) {
            throw ApiException.badRequest("schedule_mode 必须是 CRON 或 ONCE");
        }
        return mode;
    }

    private void validateTargetType(String targetType) {
        switch (targetType) {
            case "NODES", "GROUP", "TAG", "ALL" -> {
            }
            default -> throw ApiException.badRequest("target_type 必须是 NODES/GROUP/TAG/ALL");
        }
    }

    private void event(long taskId, Long targetId, String type, String message, Map<String, Object> detail) {
        repository.createEvent(taskId, targetId, type, message, detail);
    }

    private static boolean isRun(TaskView task) {
        return "RUN".equals(task.recordType());
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AgentClientException("任务执行被中断", false);
        }
    }

    private static List<Object> rawList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return new ArrayList<>(list);
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static long number(Object value, long fallback) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return value == null ? fallback : Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private static String safeError(String value) {
        if (value == null || value.isBlank()) {
            return "执行失败";
        }
        return value.length() > 1000 ? value.substring(0, 1000) : value;
    }

    private static Map<String, Object> detail(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            result.put(String.valueOf(pairs[index]), pairs[index + 1]);
        }
        return result;
    }

    private record TargetSelection(String type, List<Long> ids) {
    }
}
