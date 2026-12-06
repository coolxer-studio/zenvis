package com.coolxer.plugin.denoise.controller;

import com.coolxer.plugin.denoise.api.ResponseWrap;
import com.coolxer.plugin.denoise.model.ApiModels.AuthStatus;
import com.coolxer.plugin.denoise.model.ApiModels.HealthStatus;
import com.coolxer.plugin.denoise.service.AuthService;
import com.coolxer.plugin.denoise.service.QueryService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OpsController {

    private final QueryService queryService;
    private final AuthService authService;

    public OpsController(QueryService queryService, AuthService authService) {
        this.queryService = queryService;
        this.authService = authService;
    }

    @GetMapping("/health")
    public ResponseWrap<HealthStatus> health() {
        return ResponseWrap.success(queryService.health());
    }

    @GetMapping("/auth")
    public ResponseWrap<AuthStatus> auth(HttpServletRequest request) {
        return ResponseWrap.success(authService.status(request));
    }
}
