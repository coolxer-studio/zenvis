package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.api.PageData;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskCreateRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskTargetView;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskView;
import com.coolxer.plugin.node.manager.repository.NodeRepository;
import com.coolxer.plugin.node.manager.repository.TaskRepository;
import com.coolxer.plugin.node.manager.repository.UploadRepository;
import com.coolxer.plugin.node.manager.repository.UploadRepository.UploadPart;
import com.coolxer.plugin.node.manager.repository.UploadRepository.UploadRecord;
import com.coolxer.plugin.node.manager.util.JsonSupport;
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
    private static final Set<String> SCHEDULE_STATUS = Set.of("ENABLED", "DISABLED");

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
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("command", request.command());
        payload.put("script_content", request.scriptContent());
        payload.put("interpreter", request.interpreter());
        payload.put("args", request.args() == null ? List.of() : request.args());
        payload.put("cwd", request.cwd());
        payload.put("env", request.env() == null ? Map.of() : request.env());
        payload.put("timeout_seconds", request.timeoutSeconds() == null ? 300 : request.timeoutSeconds());
        payload.put("target_type", request.targetType() == null ? "NODES" : request.targetType().toUpperCase());
        payload.put("target_ids", request.targetIds() == null ? List.of() : request.targetIds());
        String name = request.name() == null || request.name().isBlank()
                ? "周期任务 " + java.time.LocalDateTime.now()
                : request.name().trim();
        String cron = request.cronExpr().trim();
        boolean enabled = request.scheduleEnabled() == null || request.scheduleEnabled();
        List<NodeView> targets = resolveTargets(request);
        long id = repository.createSchedule(name, request.taskType().toUpperCase(), payload, cron,
                enabled, operator.id(), targets.size());
        repository.createTargets(id, targets.stream()
                .map(node -> new TaskRepository.TargetSeed(node.id(), node.nodeUid(), node.name()))
                .toList());
        if (enabled) {
            scheduleNext(id, cron);
        }
        return repository.find(id);
    }

    public TaskView toggle(long taskId, AuthService.Operator operator) {
        TaskView task = detail(taskId);
        if (isRun(task)) {
            throw ApiException.badRequest("执行实例不支持启停，只能对其所属周期任务操作");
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
            throw ApiException.badRequest("执行实例不能再次立即执行，请在周期任务定义上操作");
        }
        List<NodeView> targets = targetsOfDefinition(definition);
        if (targets.isEmpty()) {
            throw ApiException.badRequest("周期任务目标为空，请编辑任务后重试");
        }
        long runId = repository.createRun(definition.name() + "（" + java.time.LocalDateTime.now() + "）",
                definition.taskType(), definition.payload(), operator.id(), null, taskId, targets.size());
        repository.createTargets(runId, targets.stream()
                .map(node -> new TaskRepository.TargetSeed(node.id(), node.nodeUid(), node.name()))
                .toList());
        submit(runId);
        return repository.find(runId);
    }

    public TaskView runFromSchedule(TaskRepository.ScheduleTask definition, AuthService.Operator operator) {
        List<NodeView> targets = resolveFromPayload(definition.payload());
        if (targets.isEmpty()) {
            repository.markLastRunStatus(definition.id(), "SKIPPED");
            LOG.warn("周期任务定义目标为空，跳过执行 task={}", definition.id());
            return null;
        }
        long runId = repository.createRun(definition.name() + "（" + java.time.LocalDateTime.now() + "）",
                definition.taskType(), definition.payload(), operator.id(), null, definition.id(),
                targets.size());
        repository.createTargets(runId, targets.stream()
                .map(node -> new TaskRepository.TargetSeed(node.id(), node.nodeUid(), node.name()))
                .toList());
        submit(runId);
        repository.markLastRunStatus(definition.id(), "RUNNING");
        return repository.find(runId);
    }

    public TaskView retry(long taskId, AuthService.Operator operator) {
        TaskView source = repository.find(taskId);
        if (source == null) {
            throw ApiException.notFound("任务不存在");
        }
        List<TaskRepository.RetryTarget> retryTargets = repository.retryTargets(taskId);
        if (retryTargets.isEmpty()) {
            throw ApiException.badRequest("没有可重试的失败目标");
        }
        long id = repository.createRun(source.name() + "（重试）", source.taskType(),
                source.payload(), operator.id(), taskId, null, retryTargets.size());
        repository.createTargets(id, retryTargets.stream()
                .map(target -> new TaskRepository.TargetSeed(target.nodeId(), target.nodeUid(), target.nodeName()))
                .toList());
        submit(id);
        return repository.find(id);
    }

    public PageData<TaskView> list(String status, String type, String keyword, int page, int perPage) {
        return new PageData<>(repository.list(status, type, keyword, page, perPage),
                repository.count(status, type, keyword), Math.max(1, page), Math.max(1, Math.min(200, perPage)));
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
        if (SCHEDULE_STATUS.contains(task.status())) {
            throw ApiException.badRequest("周期任务定义为启停控制，不能取消；执行实例可在运行中取消");
        }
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
                repository.updateTarget(target.id(), "CANCELED", "任务已取消", null);
            }
        }
        repository.finalizeTask(taskId);
    }

    public int cleanup(int retentionDays) {
        return repository.cleanup(retentionDays);
    }

    public void scheduleNext(long taskId, String cronExpr) {
        Instant next = nextRun(cronExpr);
        repository.setNextRun(taskId, next);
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
        for (TaskTargetView target : task.targets()) {
            TaskView current = repository.find(taskId);
            if (current != null && "CANCELED".equals(current.status())) {
                if (!TERMINAL_TARGET.contains(target.status())) {
                    repository.updateTarget(target.id(), "CANCELED", "任务已取消", null);
                }
                continue;
            }
            if (TERMINAL_TARGET.contains(target.status())) {
                continue;
            }
            NodeView node = nodes.find(target.nodeId());
            if (node == null || !node.enabled()) {
                repository.updateTarget(target.id(), "SKIPPED", "节点不存在或已停用", null);
                continue;
            }
            if (credentials.keyId(node.id()) == null) {
                repository.updateTarget(target.id(), "SKIPPED",
                        "节点未配置签名密钥：请在节点详情生成密钥，并把公钥/Key ID 填入 Agent 的 platform_public_keys", null);
                continue;
            }
            try {
                executeJobTarget(task, target, node);
            } catch (AgentClientException exception) {
                repository.updateTarget(target.id(), exception.timeout() ? "TIMEOUT" : "FAILED",
                        exception.getMessage(), null);
            } catch (Exception exception) {
                LOG.warn("目标执行异常 task={} node={}: {}", taskId, node.id(), exception.getMessage());
                repository.updateTarget(target.id(), "FAILED", safeError(exception.getMessage()), null);
            }
        }
        repository.finalizeTask(taskId);
        if (task.scheduleRunOfTaskId() != null) {
            TaskView run = repository.find(taskId);
            repository.markLastRunStatus(task.scheduleRunOfTaskId(),
                    run == null ? "FAILED" : run.status());
        }
    }

    private void executeJobTarget(TaskView task, TaskTargetView target, NodeView node) {
        repository.updateTargetRunning(target.id());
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
                repository.updateTarget(target.id(), "CANCELED", "任务已取消", null);
                return;
            }
            Map<String, Object> job = agent.job(node, jobId);
            String status = string(job.get("status"));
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
            result.put("exit_code", job.get("exit_code"));
            result.put("stdout", job.get("stdout"));
            result.put("stderr", job.get("stderr"));
            result.put("truncated", job.get("truncated"));
            result.put("error", job.get("error"));
            repository.updateTarget(target.id(), mapped, string(job.get("error")), JsonSupport.write(result));
            return;
        }
        try {
            agent.cancelJob(node, jobId);
        } catch (Exception ignored) {
            // Best effort.
        }
        repository.updateTarget(target.id(), "TIMEOUT", "平台等待 Agent 任务超时", null);
    }

    public Map<String, Object> fileRun(NodeView node, long uploadId, String targetPath,
                                       String mode, boolean overwrite) {
        if (targetPath == null || targetPath.isBlank()) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "target_path 不能为空");
        }
        UploadRecord upload = uploads.find(uploadId);
        if (upload == null) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "文件暂存记录不存在");
        }
        Map<String, Object> initiated = agent.initUpload(node, targetPath.trim(), upload.size(),
                mode == null || mode.isBlank() ? "0644" : mode.trim(), overwrite);
        String agentUploadId = string(initiated.get("upload_id"));
        if (agentUploadId.isBlank()) {
            throw new AgentClientException("Agent 未返回 upload_id", false);
        }
        long offset = 0;
        for (UploadPart part : uploads.parts(uploadId)) {
            byte[] content = uploadService.readPart(part);
            agent.uploadChunk(node, agentUploadId, offset, content, part.sha256());
            offset += content.length;
        }
        if (offset != upload.size()) {
            throw new AgentClientException("暂存分块总大小与文件大小不一致", false);
        }
        agent.completeUpload(node, agentUploadId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("bytes", offset);
        result.put("destination", targetPath.trim());
        return result;
    }

    private List<NodeView> resolveTargets(TaskCreateRequest request) {
        String targetType = request.targetType() == null ? "NODES" : request.targetType().toUpperCase();
        List<Long> ids = request.targetIds() == null ? List.of() : request.targetIds();
        switch (targetType) {
            case "NODES", "GROUP", "TAG", "ALL" -> {
            }
            default -> throw ApiException.badRequest("target_type 必须是 NODES/GROUP/TAG/ALL");
        }
        return resolveFromPayload(Map.of("target_type", targetType, "target_ids", ids));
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
            default -> throw ApiException.badRequest("task_type 必须是 SCRIPT/COMMAND");
        }
        if (request.cronExpr() == null || request.cronExpr().isBlank()) {
            throw ApiException.badRequest("cron_expr 不能为空（周期任务必填）");
        }
        nextRun(request.cronExpr());
    }

    private static boolean isRun(TaskView task) {
        return !SCHEDULE_STATUS.contains(task.status());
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
}
