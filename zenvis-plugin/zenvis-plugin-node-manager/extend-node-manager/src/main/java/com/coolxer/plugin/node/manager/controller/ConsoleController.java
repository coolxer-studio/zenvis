package com.coolxer.plugin.node.manager.controller;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.api.ResponseWrap;
import com.coolxer.plugin.node.manager.model.ApiModels.ConsoleFileRunRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import com.coolxer.plugin.node.manager.service.AgentClientException;
import com.coolxer.plugin.node.manager.service.AuthService;
import com.coolxer.plugin.node.manager.service.NodeService;
import com.coolxer.plugin.node.manager.service.TaskService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class ConsoleController {

    private final TaskService tasks;
    private final NodeService nodes;
    private final AuthService auth;

    public ConsoleController(TaskService tasks, NodeService nodes, AuthService auth) {
        this.tasks = tasks;
        this.nodes = nodes;
        this.auth = auth;
    }

    @PostMapping("/console/file-run")
    public ResponseWrap<List<Map<String, Object>>> fileRun(
            @RequestBody(required = false) ConsoleFileRunRequest request, HttpServletRequest httpRequest) {
        auth.requireWrite(httpRequest);
        if (request == null || request.nodeIds() == null || request.nodeIds().isEmpty()) {
            throw ApiException.badRequest("node_ids 不能为空");
        }
        if (request.fileUploadId() == null || request.fileUploadId() <= 0) {
            throw ApiException.badRequest("file_upload_id 不能为空");
        }
        if (request.targetPath() == null || request.targetPath().isBlank()) {
            throw ApiException.badRequest("target_path 不能为空");
        }
        List<Map<String, Object>> results = new ArrayList<>();
        for (Long nodeId : request.nodeIds()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("node_id", nodeId);
            try {
                NodeView node = nodes.detail(nodeId);
                Map<String, Object> result = tasks.fileRun(node, request.fileUploadId(),
                        request.targetPath(), request.fileMode(),
                        request.overwrite() != null && request.overwrite());
                item.put("status", "SUCCESS");
                item.put("result", result);
            } catch (AgentClientException exception) {
                item.put("status", "FAILED");
                item.put("error", exception.getMessage());
            } catch (Exception exception) {
                item.put("status", "FAILED");
                item.put("error", exception.getMessage() == null ? "执行失败" : exception.getMessage());
            }
            results.add(item);
        }
        return ResponseWrap.success("文件下发已执行", results);
    }
}
