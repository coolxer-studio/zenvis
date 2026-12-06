package com.coolxer.plugin.node.manager.controller;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.api.ResponseWrap;
import com.coolxer.plugin.node.manager.model.ApiModels.FileCompleteRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.FileStartRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.FileStartView;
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
import org.springframework.web.multipart.MultipartFile;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class FileController {

    private final UploadService service;
    private final AuthService auth;

    public FileController(UploadService service, AuthService auth) {
        this.service = service;
        this.auth = auth;
    }

    @PostMapping("/files/chunk/start")
    public ResponseWrap<FileStartView> start(@RequestBody(required = false) FileStartRequest request,
                                             HttpServletRequest httpRequest) {
        AuthService.Operator operator = auth.requireWrite(httpRequest);
        String filename = request == null ? null : request.filename();
        return ResponseWrap.success(service.start(filename, operator.id()));
    }

    @PostMapping("/files/chunk/part")
    public ResponseWrap<Map<String, Object>> part(
            @RequestParam(value = "uploadId", required = false) String uploadId,
            @RequestParam(value = "partNumber", required = false) Integer partNumber,
            @RequestParam(value = "partSize", required = false) Long partSize,
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestHeader(value = "X-Part-Sha256", required = false) String sha256,
            HttpServletRequest httpRequest) {
        auth.requireWrite(httpRequest);
        long fileId = parseUploadId(uploadId);
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("file 不能为空");
        }
        if (partNumber == null || partNumber <= 0) {
            throw ApiException.badRequest("partNumber 必须从 1 开始");
        }
        try {
            byte[] body = file.getBytes();
            String actual = sha256 == null || sha256.isBlank() ? sha256Hex(body) : sha256;
            service.putPart(fileId, partNumber, partSize == null ? body.length : partSize, actual, body);
            return ResponseWrap.success(Map.of("eTag", actual.toLowerCase()));
        } catch (java.io.IOException exception) {
            throw ApiException.badRequest("无法读取上传分块");
        }
    }

    @PostMapping("/files/chunk/complete")
    public ResponseWrap<Map<String, Object>> complete(
            @RequestBody(required = false) FileCompleteRequest request,
            HttpServletRequest httpRequest) {
        auth.requireWrite(httpRequest);
        if (request == null || request.uploadId() == null || request.uploadId() <= 0) {
            throw ApiException.badRequest("uploadId 不能为空");
        }
        UploadView file = service.complete(request.uploadId(), request);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("value", file.id());
        result.put("filename", file.fileName());
        result.put("size", file.size());
        return ResponseWrap.success("任务文件上传完成", result);
    }

    @GetMapping("/files/{id}")
    public ResponseWrap<UploadView> get(@PathVariable("id") long id) {
        return ResponseWrap.success(service.view(id));
    }

    private long parseUploadId(String uploadId) {
        try {
            return Long.parseLong(uploadId);
        } catch (Exception exception) {
            throw ApiException.badRequest("uploadId 不合法");
        }
    }

    private String sha256Hex(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (Exception exception) {
            throw new IllegalStateException("无法计算文件分块摘要", exception);
        }
    }
}
