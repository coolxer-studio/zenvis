package com.coolxer.plugin.node.manager.controller;

import com.coolxer.plugin.node.manager.api.ResponseWrap;
import com.coolxer.plugin.node.manager.model.ApiModels.AgentManifest;
import com.coolxer.plugin.node.manager.model.ApiModels.SettingsSaveRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.SettingsView;
import com.coolxer.plugin.node.manager.service.AgentManifestService;
import com.coolxer.plugin.node.manager.service.AuthService;
import com.coolxer.plugin.node.manager.service.PollingScheduler;
import com.coolxer.plugin.node.manager.service.RetentionScheduler;
import com.coolxer.plugin.node.manager.service.SettingsService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SettingsController {

    private final SettingsService settings;
    private final AuthService auth;
    private final AgentManifestService manifest;
    private final PollingScheduler pollingScheduler;
    private final RetentionScheduler retentionScheduler;

    public SettingsController(SettingsService settings, AuthService auth,
                              AgentManifestService manifest, PollingScheduler pollingScheduler,
                              RetentionScheduler retentionScheduler) {
        this.settings = settings;
        this.auth = auth;
        this.manifest = manifest;
        this.pollingScheduler = pollingScheduler;
        this.retentionScheduler = retentionScheduler;
    }

    @GetMapping("/settings")
    public ResponseWrap<SettingsView> get() {
        return ResponseWrap.success(settings.view());
    }

    @PostMapping("/settings/save")
    public ResponseWrap<SettingsView> save(@RequestBody(required = false) SettingsSaveRequest request,
                                           HttpServletRequest httpRequest) {
        auth.requireWrite(httpRequest);
        settings.save(request);
        return ResponseWrap.success("设置已保存", settings.view());
    }

    @GetMapping("/agent/manifest")
    public ResponseWrap<AgentManifest> agentManifest(HttpServletRequest request) {
        return ResponseWrap.success(manifest.manifest(request));
    }
}
