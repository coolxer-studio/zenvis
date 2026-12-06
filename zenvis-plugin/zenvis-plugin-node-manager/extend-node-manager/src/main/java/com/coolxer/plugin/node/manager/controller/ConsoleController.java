package com.coolxer.plugin.node.manager.controller;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.api.ResponseWrap;
import com.coolxer.plugin.node.manager.model.ApiModels.ConsoleFileRunRequest;
import com.coolxer.plugin.node.manager.service.AuthService;
import com.coolxer.plugin.node.manager.service.TaskService;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskTargetView;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskView;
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
    private final AuthService auth;

    public ConsoleController(TaskService tasks, AuthService auth) {
        this.tasks = tasks;
        this.auth = auth;
    }

    @PostMapping("/console/file-run")
    public ResponseWrap<List<Map<String, Object>>> fileRun(
            @RequestBody(required = false) ConsoleFileRunRequest request, HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        if (request == null || request.nodeIds() == null || request.nodeIds().isEmpty()) {
            throw ApiException.badRequest("node_ids 不能为空");
        }
        if (request.fileId() == null || request.fileId() <= 0) {
            throw ApiException.badRequest("file_id 不能为空");
        }
        if (request.targetPath() == null || request.targetPath().isBlank()) {
            throw ApiException.badRequest("target_path 不能为空");
        }
        TaskView run = tasks.terminalFileRun(request.nodeIds(), request.fileId(), request.targetPath(),
                request.fileMode(), request.overwrite() != null && request.overwrite(),
                operator);
        List<Map<String, Object>> results = new ArrayList<>();
        for (TaskTargetView target : run.targets()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("run_id", run.id());
            item.put("node_id", target.nodeId());
            item.put("status", target.status());
            item.put("result", target.result());
            item.put("error", target.errorSummary());
            results.add(item);
        }
        return ResponseWrap.success("文件下发已执行", results);
    }
}
