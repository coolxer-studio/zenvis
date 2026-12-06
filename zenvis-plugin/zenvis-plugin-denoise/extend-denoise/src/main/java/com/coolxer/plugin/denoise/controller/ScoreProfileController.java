package com.coolxer.plugin.denoise.controller;

import com.coolxer.plugin.denoise.api.PageData;
import com.coolxer.plugin.denoise.api.ResponseWrap;
import com.coolxer.plugin.denoise.model.ApiModels.ScoreProfileUpsert;
import com.coolxer.plugin.denoise.model.ApiModels.ScoreProfileView;
import com.coolxer.plugin.denoise.service.AuthService;
import com.coolxer.plugin.denoise.service.ScoreProfileService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/score-profiles")
public class ScoreProfileController {

    private final ScoreProfileService service;
    private final AuthService authService;

    public ScoreProfileController(ScoreProfileService service, AuthService authService) {
        this.service = service;
        this.authService = authService;
    }

    @GetMapping
    public ResponseWrap<PageData<ScoreProfileView>> list(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "perPage", defaultValue = "20") int perPage) {
        return ResponseWrap.success(service.search(page, perPage));
    }

    @GetMapping("/{id}")
    public ResponseWrap<ScoreProfileView> detail(@PathVariable("id") long id) {
        return ResponseWrap.success(service.detail(id));
    }

    @PostMapping
    public ResponseWrap<ScoreProfileView> create(@RequestBody(required = false) ScoreProfileUpsert request,
                                                 HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        return ResponseWrap.success("评分 Profile 创建成功", service.create(request, operator));
    }

    @PostMapping("/{id}/update")
    public ResponseWrap<ScoreProfileView> update(@PathVariable("id") long id,
                                                 @RequestBody(required = false) ScoreProfileUpsert request,
                                                 HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        return ResponseWrap.success("评分 Profile 更新成功", service.update(id, request, operator));
    }

    @PostMapping("/{id}/activate")
    public ResponseWrap<ScoreProfileView> activate(@PathVariable("id") long id,
                                                   HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        return ResponseWrap.success("评分 Profile 已激活", service.activate(id, operator));
    }

    @DeleteMapping("/{id}")
    public ResponseWrap<Object> delete(@PathVariable("id") long id, HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        service.delete(id, operator);
        return ResponseWrap.success("评分 Profile 已删除", null);
    }
}
