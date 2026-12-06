package com.coolxer.plugin.node.manager.controller;

import com.coolxer.plugin.node.manager.api.ResponseWrap;
import com.coolxer.plugin.node.manager.model.ApiModels.UploadInitRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.UploadView;
import com.coolxer.plugin.node.manager.service.AuthService;
import com.coolxer.plugin.node.manager.service.UploadService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UploadController {

    private final UploadService service;
    private final AuthService auth;

    public UploadController(UploadService service, AuthService auth) {
        this.service = service;
        this.auth = auth;
    }

    @PostMapping("/uploads/init")
    public ResponseWrap<UploadView> init(@RequestBody(required = false) UploadInitRequest request,
                                         HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        return ResponseWrap.success(service.init(request, operator.id()));
    }

    @PostMapping("/uploads/{id}/parts")
    public ResponseWrap<UploadView> part(@PathVariable("id") long id,
                                         @RequestParam(value = "part_no", defaultValue = "0") int partNo,
                                         @RequestParam("offset") long offset,
                                         @RequestHeader("X-Part-Sha256") String sha256,
                                         @RequestBody(required = false) byte[] body,
                                         HttpServletRequest httpRequest) {
        auth.requireWrite(httpRequest);
        return ResponseWrap.success(service.putPart(id, partNo, offset, sha256, body));
    }

    @PostMapping("/uploads/{id}/complete")
    public ResponseWrap<UploadView> complete(@PathVariable("id") long id, HttpServletRequest httpRequest) {
        auth.requireWrite(httpRequest);
        return ResponseWrap.success("文件分块已就绪", service.complete(id));
    }

    @GetMapping("/uploads/{id}")
    public ResponseWrap<UploadView> get(@PathVariable("id") long id) {
        return ResponseWrap.success(service.view(id));
    }
}
