package com.coolxer.plugin.node.manager.controller;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.api.ResponseWrap;
import com.coolxer.plugin.node.manager.model.ApiModels.ShellCreateRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.ShellInputRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.ShellOutputView;
import com.coolxer.plugin.node.manager.model.ApiModels.ShellResizeRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.ShellSessionView;
import com.coolxer.plugin.node.manager.service.AuthService;
import com.coolxer.plugin.node.manager.service.ShellService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ShellController {

    private final ShellService service;
    private final AuthService auth;

    public ShellController(ShellService service, AuthService auth) {
        this.service = service;
        this.auth = auth;
    }

    @PostMapping("/shell/sessions")
    public ResponseWrap<ShellSessionView> create(@RequestBody(required = false) ShellCreateRequest request,
                                                 HttpServletRequest httpRequest) {
        if (request == null || request.nodeId() == null || request.nodeId() <= 0) {
            throw ApiException.badRequest("node_id 不能为空");
        }
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        return ResponseWrap.success("终端会话已创建", service.create(request.nodeId(), request.cols(),
                request.rows(), operator, auth.sourceIp(httpRequest)));
    }

    @PostMapping("/shell/sessions/{id}/input")
    public ResponseWrap<Object> input(@PathVariable("id") String id,
                                      @RequestBody(required = false) ShellInputRequest request,
                                      HttpServletRequest httpRequest) {
        auth.requireWrite(httpRequest);
        service.input(id, request == null ? null : request.dataBase64(), auth.sourceIp(httpRequest));
        return ResponseWrap.success("输入已接受", null);
    }

    @GetMapping("/shell/sessions/{id}/output")
    public ResponseWrap<ShellOutputView> output(@PathVariable("id") String id,
                                                @RequestParam(value = "cursor", defaultValue = "0") long cursor,
                                                @RequestParam(value = "wait_ms", defaultValue = "20000") int waitMillis) {
        return ResponseWrap.success(service.output(id, cursor, waitMillis));
    }

    @PostMapping("/shell/sessions/{id}/resize")
    public ResponseWrap<Object> resize(@PathVariable("id") String id,
                                       @RequestBody(required = false) ShellResizeRequest request,
                                       HttpServletRequest httpRequest) {
        auth.requireWrite(httpRequest);
        service.resize(id, request == null ? null : request.cols(), request == null ? null : request.rows());
        return ResponseWrap.success("终端尺寸已更新", null);
    }

    @PostMapping("/shell/sessions/{id}/close")
    public ResponseWrap<Object> close(@PathVariable("id") String id, HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        service.close(id, operator, auth.sourceIp(httpRequest));
        return ResponseWrap.success("终端会话已关闭", null);
    }
}
