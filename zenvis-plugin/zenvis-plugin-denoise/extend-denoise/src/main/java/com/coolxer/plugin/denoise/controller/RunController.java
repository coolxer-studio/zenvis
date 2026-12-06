package com.coolxer.plugin.denoise.controller;

import com.coolxer.plugin.denoise.api.PageData;
import com.coolxer.plugin.denoise.api.ResponseWrap;
import com.coolxer.plugin.denoise.model.ApiModels.RunDetail;
import com.coolxer.plugin.denoise.model.ApiModels.RunRequest;
import com.coolxer.plugin.denoise.model.ApiModels.RunView;
import com.coolxer.plugin.denoise.service.AuthService;
import com.coolxer.plugin.denoise.service.DenoiseWorker;
import com.coolxer.plugin.denoise.service.RunService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/runs")
public class RunController {

    private final RunService runService;
    private final DenoiseWorker worker;
    private final AuthService authService;

    public RunController(RunService runService, DenoiseWorker worker, AuthService authService) {
        this.runService = runService;
        this.worker = worker;
        this.authService = authService;
    }

    @GetMapping
    public ResponseWrap<PageData<RunView>> list(
            @RequestParam(value = "from", required = false) String from,
            @RequestParam(value = "to", required = false) String to,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "mode", required = false) String mode,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "perPage", defaultValue = "20") int perPage) {
        return ResponseWrap.success(runService.list(from, to, status, mode, page, perPage));
    }

    @GetMapping("/{run_id}")
    public ResponseWrap<RunDetail> detail(@PathVariable("run_id") String runId) {
        return ResponseWrap.success(runService.detail(runId));
    }

    @PostMapping
    public ResponseWrap<RunView> trigger(@RequestBody(required = false) RunRequest request,
                                         HttpServletRequest httpRequest) {
        AuthService.Operator operator = authService.requireWrite(httpRequest);
        return ResponseWrap.success("手动降噪任务已提交", worker.triggerManual(request, operator));
    }
}
