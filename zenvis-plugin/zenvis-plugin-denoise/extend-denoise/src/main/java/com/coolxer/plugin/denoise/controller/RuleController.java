package com.coolxer.plugin.denoise.controller;

import com.coolxer.plugin.denoise.api.PageData;
import com.coolxer.plugin.denoise.api.ResponseWrap;
import com.coolxer.plugin.denoise.model.ApiModels.RuleCompileRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RuleCompileResult;
import com.coolxer.plugin.denoise.model.ApiModels.RuleMarkProcessedRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RuleReorderRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RuleTestRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RuleTestResult;
import com.coolxer.plugin.denoise.model.ApiModels.RuleUpsert;
import com.coolxer.plugin.denoise.model.ApiModels.RuleValidateRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RuleView;
import com.coolxer.plugin.denoise.service.AuthService;
import com.coolxer.plugin.denoise.service.RuleService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.List;

@RestController
@RequestMapping("/rules")
public class RuleController {

    private final RuleService service;
    private final AuthService authService;

    public RuleController(RuleService service, AuthService authService) {
        this.service = service;
        this.authService = authService;
    }

    @GetMapping
    public ResponseWrap<PageData<RuleView>> list(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "perPage", defaultValue = "20") int perPage,
            @RequestParam(value = "stage", required = false) String stage,
            @RequestParam(value = "rule_type", required = false) String ruleType,
            @RequestParam(value = "enabled", required = false) Boolean enabled,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "keyword", required = false) String keyword) {
        return ResponseWrap.success(service.search(stage, ruleType, enabled, status, keyword,
                page, perPage));
    }

    @GetMapping("/{id}")
    public ResponseWrap<RuleView> detail(@PathVariable("id") long id) {
        return ResponseWrap.success(service.detail(id));
    }

    @PostMapping
    public ResponseWrap<RuleView> create(@RequestBody(required = false) RuleUpsert request,
                                         HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        return ResponseWrap.success("规则创建成功", service.create(request, operator));
    }

    @PostMapping("/{id}/update")
    public ResponseWrap<RuleView> update(@PathVariable("id") long id,
                                         @RequestBody(required = false) RuleUpsert request,
                                         HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        return ResponseWrap.success("规则更新成功", service.update(id, request, operator));
    }

    @PostMapping("/{id}/enable")
    public ResponseWrap<RuleView> enable(@PathVariable("id") long id, HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        return ResponseWrap.success("规则已启用", service.setEnabled(id, true, operator));
    }

    @PostMapping("/{id}/disable")
    public ResponseWrap<RuleView> disable(@PathVariable("id") long id, HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        return ResponseWrap.success("规则已停用", service.setEnabled(id, false, operator));
    }

    @PostMapping("/{id}/reorder")
    public ResponseWrap<RuleView> reorder(@PathVariable("id") long id,
                                          @RequestBody(required = false) RuleReorderRequest request,
                                          HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        if (request == null || request.priority() == null) {
            throw com.coolxer.plugin.denoise.api.ApiException.badRequest("priority 不能为空");
        }
        return ResponseWrap.success("规则顺序已更新", service.reorder(id, request.priority(), operator));
    }

    @PostMapping("/{id}/revoke")
    public ResponseWrap<RuleView> revoke(@PathVariable("id") long id, HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        return ResponseWrap.success("规则已撤销", service.revoke(id, operator));
    }

    @PostMapping("/mark-processed")
    public ResponseWrap<List<RuleView>> markProcessed(
            @RequestBody(required = false) RuleMarkProcessedRequest request,
            HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        return ResponseWrap.success("事件已标记为已处理",
                service.markProcessed(request, operator));
    }

    @DeleteMapping("/{id}")
    public ResponseWrap<Object> delete(@PathVariable("id") long id, HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        service.delete(id, operator);
        return ResponseWrap.success("规则已删除", null);
    }

    @PostMapping("/validate")
    public ResponseWrap<Map<String, Object>> validate(@RequestBody(required = false) RuleValidateRequest request) {
        return ResponseWrap.success(service.validateConditions(request == null ? null : request.conditions()));
    }

    @PostMapping("/compile")
    public ResponseWrap<RuleCompileResult> compile(@RequestBody(required = false) RuleCompileRequest request) {
        return ResponseWrap.success(service.compile(request));
    }

    @PostMapping("/test")
    public ResponseWrap<RuleTestResult> test(@RequestBody(required = false) RuleTestRequest request) {
        return ResponseWrap.success(service.test(request));
    }
}
