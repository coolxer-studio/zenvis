package com.coolxer.plugin.denoise.controller;

import com.coolxer.plugin.denoise.api.ResponseWrap;
import com.coolxer.plugin.denoise.model.ApiModels.ScheduleUpsert;
import com.coolxer.plugin.denoise.model.ApiModels.ScheduleView;
import com.coolxer.plugin.denoise.service.AuthService;
import com.coolxer.plugin.denoise.service.ScheduleService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/schedule")
public class ScheduleController {

    private final ScheduleService scheduleService;
    private final AuthService authService;

    public ScheduleController(ScheduleService scheduleService, AuthService authService) {
        this.scheduleService = scheduleService;
        this.authService = authService;
    }

    @GetMapping
    public ResponseWrap<ScheduleView> detail() {
        return ResponseWrap.success(scheduleService.view());
    }

    @PutMapping
    public ResponseWrap<ScheduleView> update(@RequestBody(required = false) ScheduleUpsert request,
                                             HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        return ResponseWrap.success("定时任务配置已保存", scheduleService.update(request, operator));
    }
}
