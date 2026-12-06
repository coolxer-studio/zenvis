package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.api.PageData;
import com.coolxer.plugin.node.manager.model.ApiModels.BulkRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.MetricPoint;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeUpsert;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import com.coolxer.plugin.node.manager.model.ApiModels.OverviewView;
import com.coolxer.plugin.node.manager.model.ApiModels.TagView;
import com.coolxer.plugin.node.manager.repository.ClickHouseMetricsRepository;
import com.coolxer.plugin.node.manager.repository.GroupRepository;
import com.coolxer.plugin.node.manager.repository.NodeRepository;
import com.coolxer.plugin.node.manager.repository.TagRepository;
import com.coolxer.plugin.node.manager.repository.TaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class NodeService {

    private static final Logger LOG = LoggerFactory.getLogger(NodeService.class);

    private final NodeRepository nodes;
    private final GroupRepository groups;
    private final TagRepository tags;
    private final AgentClient agent;
    private final ClickHouseMetricsRepository metrics;
    private final SettingsService settings;
    private final TaskRepository tasks;
    private final NodeCredentialService credentials;
    private final Map<Long, Integer> failures = new ConcurrentHashMap<>();

    public NodeService(NodeRepository nodes, GroupRepository groups, TagRepository tags, AgentClient agent,
                       ClickHouseMetricsRepository metrics, SettingsService settings,
                       TaskRepository tasks, NodeCredentialService credentials) {
        this.nodes = nodes;
        this.groups = groups;
        this.tags = tags;
        this.agent = agent;
        this.metrics = metrics;
        this.settings = settings;
        this.tasks = tasks;
        this.credentials = credentials;
    }

    public PageData<NodeView> list(String keyword, String status, Long groupId, Boolean enabled,
                                   int page, int perPage) {
        return new PageData<>(nodes.list(keyword, status, groupId, enabled, page, perPage),
                nodes.count(keyword, status, groupId, enabled), Math.max(1, page),
                Math.max(1, Math.min(500, perPage)));
    }

    public NodeView detail(long id) {
        NodeView node = nodes.find(id);
        if (node == null) {
            throw ApiException.notFound("节点不存在");
        }
        return node;
    }

    public NodeView create(NodeUpsert request, AuthService.Operator operator, String sourceIp) {
        validate(request);
        long id = nodes.create(request, operator.id());
        credentials.ensureFor(id);
        return detail(id);
    }

    public NodeView update(NodeUpsert request, AuthService.Operator operator, String sourceIp) {
        if (request == null || request.id() == null) {
            throw ApiException.badRequest("id 不能为空");
        }
        validate(request);
        nodes.update(request.id(), request);
        return detail(request.id());
    }

    public void delete(long id, AuthService.Operator operator, String sourceIp) {
        nodes.delete(id);
        credentials.delete(id);
        failures.remove(id);
    }

    public Map<String, Object> test(long id, AuthService.Operator operator, String sourceIp) {
        NodeView node = detail(id);
        long started = System.currentTimeMillis();
        Map<String, Object> health = agent.health(node);
        long latency = System.currentTimeMillis() - started;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reachable", true);
        result.put("latency_ms", latency);
        result.put("health", health);
        return result;
    }

    public NodeView refresh(long id, AuthService.Operator operator, String sourceIp) {
        NodeView node = detail(id);
        if (!node.enabled()) {
            throw ApiException.badRequest("节点已停用");
        }
        poll(node);
        return detail(id);
    }

    public void bulk(BulkRequest request, AuthService.Operator operator, String sourceIp) {
        if (request == null || request.ids() == null || request.ids().isEmpty()) {
            throw ApiException.badRequest("ids 不能为空");
        }
        String action = request.action() == null ? "" : request.action().toUpperCase();
        switch (action) {
            case "ENABLE" -> request.ids().forEach(id -> nodes.setEnabled(id, true));
            case "DISABLE" -> request.ids().forEach(id -> nodes.setEnabled(id, false));
            case "DELETE" -> request.ids().forEach(nodes::delete);
            case "MOVE" -> {
                if (request.groupId() == null) {
                    throw ApiException.badRequest("groupId 不能为空");
                }
                nodes.moveGroup(request.ids(), request.groupId());
            }
            default -> throw ApiException.badRequest("action 必须是 ENABLE/DISABLE/DELETE/MOVE");
        }
    }

    public OverviewView overview() {
        Map<String, Long> statusCounts = nodes.statusCounts();
        long online = statusCounts.getOrDefault("ONLINE", 0L);
        long offline = statusCounts.getOrDefault("OFFLINE", 0L);
        long unknown = statusCounts.getOrDefault("UNKNOWN", 0L) + statusCounts.getOrDefault("DEGRADED", 0L);
        long disabled = statusCounts.getOrDefault("DISABLED", 0L);
        return new OverviewView(nodes.total(), online, offline, unknown, disabled, groups.total(), tags.total(),
                tasks.runningCount(), tasks.failedCount(), nodes.list(null, null, null, null, 1, 8));
    }

    public List<MetricPoint> metrics(long id, int hours) {
        NodeView node = detail(id);
        int safeHours = Math.max(1, Math.min(720, hours));
        Instant to = Instant.now();
        Instant from = to.minus(safeHours, ChronoUnit.HOURS);
        return metrics.query(node.nodeUid(), from, to, Math.min(10000, safeHours * 120));
    }

    public void poll(NodeView node) {
        if (credentials.signer(node.id()) == null) {
            LOG.debug("节点未配置签名密钥，跳过轮询 node={} {}", node.id(), node.name());
            return;
        }
        long started = System.currentTimeMillis();
        try {
            Map<String, Object> health = agent.health(node);
            Map<String, Object> values = agent.metrics(node);
            nodes.markOnline(node.id(), health, values);
            failures.remove(node.id());
            Instant collected = Instant.now();
            Object collectedAt = values.get("collected_at");
            if (collectedAt instanceof Number number) {
                collected = Instant.ofEpochMilli(number.longValue());
            }
            metrics.insertSample(node.nodeUid(), values, collected);
            metrics.insertHeartbeat(node.nodeUid(), true, System.currentTimeMillis() - started,
                    null, null, string(health.get("agent_version")), 200, null);
        } catch (AgentClientException exception) {
            int count = failures.merge(node.id(), 1, Integer::sum);
            boolean offline = count >= settings.offlineThreshold();
            nodes.markFailure(node.id(), offline, safeError(exception.getMessage()));
            long latency = System.currentTimeMillis() - started;
            metrics.insertHeartbeat(node.nodeUid(), false, latency,
                    exception.timeout() ? "TIMEOUT" : "AGENT_ERROR", exception.getMessage(),
                    null, exception.timeout() ? 504 : 502,
                    exception.timeout() ? "TIMEOUT" : "NETWORK");
        } catch (Exception exception) {
            int count = failures.merge(node.id(), 1, Integer::sum);
            nodes.markFailure(node.id(), count >= settings.offlineThreshold(), "监控失败");
            metrics.insertHeartbeat(node.nodeUid(), false, System.currentTimeMillis() - started,
                    "INTERNAL", safeError(exception.getMessage()), null, 500, "INTERNAL");
        }
    }

    public void clearFailure(long nodeId) {
        failures.remove(nodeId);
    }

    private void validate(NodeUpsert request) {
        if (request == null) {
            throw ApiException.badRequest("请求不能为空");
        }
        if (request.name() == null || request.name().isBlank()) {
            throw ApiException.badRequest("name 不能为空");
        }
        if (request.agentId() == null || request.agentId().isBlank()) {
            throw ApiException.badRequest("agent_id 不能为空");
        }
        if (request.agentUrl() == null || request.agentUrl().isBlank()) {
            throw ApiException.badRequest("agent_url 不能为空");
        }
        String type = request.nodeType() == null ? "HOST" : request.nodeType().toUpperCase();
        if (!"HOST".equals(type)) {
            throw ApiException.badRequest("首版仅支持 HOST 节点，GATEWAY/ROUTER/OTHER 已预留");
        }
        try {
            URI uri = URI.create(request.agentUrl().trim());
            if (uri.getHost() == null || uri.getUserInfo() != null
                    || (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException exception) {
            throw ApiException.badRequest("agent_url 必须是合法的 http/https 地址");
        }
        if (request.groupId() != null && groups.find(request.groupId()) == null) {
            throw ApiException.badRequest("分组不存在");
        }
        if (request.tagIds() != null) {
            List<TagView> available = tags.list();
            for (Long tagId : request.tagIds()) {
                if (tagId == null || available.stream().noneMatch(tag -> tag.id() == tagId)) {
                    throw ApiException.badRequest("标签不存在");
                }
            }
        }
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String safeError(String value) {
        if (value == null || value.isBlank()) {
            return "Agent 不可达";
        }
        return value.length() > 1000 ? value.substring(0, 1000) : value;
    }
}
