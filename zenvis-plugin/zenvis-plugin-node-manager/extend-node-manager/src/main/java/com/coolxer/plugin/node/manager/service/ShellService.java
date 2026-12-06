package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import com.coolxer.plugin.node.manager.model.ApiModels.ShellOutputView;
import com.coolxer.plugin.node.manager.model.ApiModels.ShellSessionView;
import com.coolxer.plugin.node.manager.repository.ShellRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Base64;
import java.util.Map;

@Service
public class ShellService {

    private final ShellRepository repository;
    private final NodeService nodes;
    private final AgentClient agent;
    public ShellService(ShellRepository repository, NodeService nodes, AgentClient agent) {
        this.repository = repository;
        this.nodes = nodes;
        this.agent = agent;
    }

    public ShellSessionView create(long nodeId, Integer cols, Integer rows, AuthService.Operator operator,
                                   String sourceIp) {
        NodeView node = nodes.detail(nodeId);
        int safeCols = cols == null || cols <= 0 ? 120 : Math.min(500, cols);
        int safeRows = rows == null || rows <= 0 ? 32 : Math.min(300, rows);
        Map<String, Object> created = agent.createShell(node, safeCols, safeRows);
        String agentSessionId = String.valueOf(created.get("session_id"));
        if (agentSessionId.isBlank() || "null".equals(agentSessionId)) {
            throw new AgentClientException("Agent 未返回 session_id", false);
        }
        String sessionId = repository.create(nodeId, agentSessionId, safeCols, safeRows, operator.id());
        ShellRepository.Record record = require(sessionId);
        return new ShellSessionView(record.sessionUid(), record.nodeId(), record.status(), record.cols(),
                record.rows(), record.createTime(), record.lastActiveTime());
    }

    public void input(String sessionId, String dataBase64, String sourceIp) {
        ShellRepository.Record record = require(sessionId);
        ensureOpen(record);
        if (dataBase64 == null) {
            throw ApiException.badRequest("data_base64 不能为空");
        }
        byte[] data;
        try {
            data = Base64.getDecoder().decode(dataBase64);
        } catch (IllegalArgumentException exception) {
            throw ApiException.badRequest("data_base64 格式不合法");
        }
        if (data.length > 64 * 1024) {
            throw ApiException.badRequest("单次输入不能超过 64KiB");
        }
        agent.shellInput(nodes.detail(record.nodeId()), record.agentSessionId(), data);
        repository.touch(sessionId);
    }

    public ShellOutputView output(String sessionId, long cursor, int waitMillis) {
        ShellRepository.Record record = require(sessionId);
        ensureOpen(record);
        int safeWait = Math.max(0, Math.min(25000, waitMillis));
        Map<String, Object> output = agent.shellOutput(nodes.detail(record.nodeId()),
                record.agentSessionId(), cursor, safeWait);
        repository.touch(sessionId);
        return new ShellOutputView(number(output.get("cursor")), string(output.get("data_base64")),
                Boolean.TRUE.equals(output.get("eof")), Boolean.TRUE.equals(output.get("gap")));
    }

    public void resize(String sessionId, Integer cols, Integer rows) {
        ShellRepository.Record record = require(sessionId);
        ensureOpen(record);
        int safeCols = cols == null || cols <= 0 ? record.cols() : Math.min(500, cols);
        int safeRows = rows == null || rows <= 0 ? record.rows() : Math.min(300, rows);
        agent.shellResize(nodes.detail(record.nodeId()), record.agentSessionId(), safeCols, safeRows);
        repository.touch(sessionId);
    }

    public void close(String sessionId, AuthService.Operator operator, String sourceIp) {
        ShellRepository.Record record = require(sessionId);
        try {
            agent.shellClose(nodes.detail(record.nodeId()), record.agentSessionId());
        } catch (Exception ignored) {
            // The session is closed on the platform side even when the agent is unreachable.
        }
        repository.close(sessionId);
    }

    public ShellSessionView get(String sessionId) {
        ShellRepository.Record record = require(sessionId);
        return new ShellSessionView(record.sessionUid(), record.nodeId(), record.status(), record.cols(),
                record.rows(), record.createTime(), record.lastActiveTime());
    }

    public void cleanup() {
        for (ShellRepository.Record record : repository.active()) {
            if (record.lastActiveTime() == null) {
                continue;
            }
            Instant last = Instant.parse(record.lastActiveTime());
            if (last.isBefore(Instant.now().minusSeconds(900))) {
                try {
                    agent.shellClose(nodes.detail(record.nodeId()), record.agentSessionId());
                } catch (Exception ignored) {
                    // Best effort.
                }
                repository.close(record.sessionUid());
            }
        }
        repository.cleanup(Instant.now().minusSeconds(7L * 86400));
    }

    private ShellRepository.Record require(String sessionId) {
        ShellRepository.Record record = repository.find(sessionId);
        if (record == null) {
            throw ApiException.notFound("终端会话不存在");
        }
        return record;
    }

    private void ensureOpen(ShellRepository.Record record) {
        if (!"OPEN".equals(record.status())) {
            throw ApiException.conflict("终端会话已关闭");
        }
    }

    private static long number(Object value) {
        return value instanceof Number number ? number.longValue()
                : value == null ? 0 : Long.parseLong(String.valueOf(value));
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
