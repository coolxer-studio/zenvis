package com.coolxer.plugin.node.manager.controller;

import com.coolxer.plugin.node.manager.api.PageData;
import com.coolxer.plugin.node.manager.api.ResponseWrap;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskCreateRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.TaskView;
import com.coolxer.plugin.node.manager.service.AuthService;
import com.coolxer.plugin.node.manager.service.TaskService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TaskController {

    private final TaskService service;
    private final AuthService auth;

    public TaskController(TaskService service, AuthService auth) {
        this.service = service;
        this.auth = auth;
    }

    @GetMapping("/tasks/definitions")
    public ResponseWrap<PageData<TaskView>> definitions(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "per_page", defaultValue = "20") int perPage,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "task_type", required = false) String taskType,
            @RequestParam(value = "keyword", required = false) String keyword) {
        return ResponseWrap.success(service.listDefinitions(status, taskType, keyword, page, perPage));
    }

    @GetMapping("/tasks/runs")
    public ResponseWrap<PageData<TaskView>> runs(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "per_page", defaultValue = "20") int perPage,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "task_type", required = false) String taskType,
            @RequestParam(value = "keyword", required = false) String keyword) {
        return ResponseWrap.success(service.listRuns(status, taskType, keyword, page, perPage));
    }

    @GetMapping("/tasks/{id}")
    public ResponseWrap<TaskView> detail(@PathVariable("id") long id) {
        return ResponseWrap.success(service.detail(id));
    }

    @PostMapping("/tasks/create")
    public ResponseWrap<TaskView> create(@RequestBody(required = false) TaskCreateRequest request,
                                         HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        return ResponseWrap.success("任务已创建",
                service.create(request, operator));
    }

    @PostMapping("/tasks/{id}/toggle")
    public ResponseWrap<TaskView> toggle(@PathVariable("id") long id, HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        return ResponseWrap.success("任务状态已切换",
                service.toggle(id, operator));
    }

    @PostMapping("/tasks/{id}/run")
    public ResponseWrap<TaskView> run(@PathVariable("id") long id, HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        return ResponseWrap.success("执行实例已创建",
                service.runNow(id, operator));
    }

    @PostMapping("/tasks/{id}/cancel")
    public ResponseWrap<Object> cancel(@PathVariable("id") long id, HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        service.cancel(id, operator);
        return ResponseWrap.success("任务已取消", null);
    }

    @PostMapping("/tasks/{id}/retry")
    public ResponseWrap<TaskView> retry(@PathVariable("id") long id, HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        return ResponseWrap.success("重试任务已创建",
                service.retry(id, operator));
    }

    @RequestMapping(value = "/tasks/{id}", method = RequestMethod.DELETE)
    public ResponseWrap<Object> delete(@PathVariable("id") long id, HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        service.delete(id, operator);
        return ResponseWrap.success("任务已删除", null);
    }
}
