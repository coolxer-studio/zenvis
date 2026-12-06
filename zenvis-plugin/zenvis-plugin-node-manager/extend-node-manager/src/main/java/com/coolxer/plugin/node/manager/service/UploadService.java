package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.UploadInitRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.UploadView;
import com.coolxer.plugin.node.manager.repository.UploadRepository;
import com.coolxer.plugin.node.manager.repository.UploadRepository.UploadPart;
import com.coolxer.plugin.node.manager.repository.UploadRepository.UploadRecord;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;

@Service
public class UploadService {

    private final UploadRepository repository;
    private final MinioStagingService staging;
    private final SettingsService settings;

    public UploadService(UploadRepository repository, MinioStagingService staging, SettingsService settings) {
        this.repository = repository;
        this.staging = staging;
        this.settings = settings;
    }

    public UploadView init(UploadInitRequest request, String operator) {
        if (request == null || request.fileName() == null || request.fileName().isBlank()) {
            throw ApiException.badRequest("file_name 不能为空");
        }
        String fileName = request.fileName().trim();
        if (fileName.contains("/") || fileName.contains("\\") || fileName.contains("..")) {
            throw ApiException.badRequest("file_name 不能包含路径");
        }
        long size = request.size() == null ? 0 : request.size();
        if (size < 0 || size > settings.maxFileBytes()) {
            throw ApiException.badRequest("文件大小必须在 0 到 " + settings.maxFileBytes() + " 字节之间");
        }
        String mode = validateMode(request.mode());
        long id = repository.create(fileName, size, mode,
                request.overwrite() != null && request.overwrite(), settings.chunkBytes(), operator);
        return view(id);
    }

    public UploadView putPart(long uploadId, int partNo, long offset, String sha256, byte[] body) {
        if (!staging.available()) {
            throw ApiException.unavailable("平台未配置 MinIO，无法使用文件下发");
        }
        UploadRecord upload = require(uploadId);
        if (!"UPLOADING".equals(upload.status())) {
            throw ApiException.conflict("上传已完成或已中止");
        }
        if (body == null || body.length == 0) {
            throw ApiException.badRequest("分块内容不能为空");
        }
        if (body.length > upload.chunkSize()) {
            throw ApiException.badRequest("分块超过 " + upload.chunkSize() + " 字节");
        }
        long uploaded = repository.uploadedBytes(uploadId);
        if (offset != uploaded) {
            throw ApiException.badRequest("offset 不匹配，期望 " + uploaded);
        }
        if (offset + body.length > upload.size()) {
            throw ApiException.badRequest("分块超过声明文件大小");
        }
        String expected = sha256 == null ? "" : sha256.trim().toLowerCase();
        String actual = sha256Hex(body);
        if (!actual.equals(expected)) {
            throw ApiException.badRequest("分块 SHA-256 校验失败");
        }
        int safePartNo = partNo;
        if (safePartNo <= 0) {
            safePartNo = repository.parts(uploadId).size() + 1;
        }
        String objectKey = upload.objectPrefix() + String.format("%06d", safePartNo);
        staging.put(objectKey, body);
        try {
            repository.addPart(uploadId, safePartNo, offset, body.length, actual, objectKey);
        } catch (RuntimeException exception) {
            staging.removePrefix(objectKey);
            throw exception;
        }
        return view(uploadId);
    }

    public UploadView complete(long uploadId) {
        UploadRecord upload = require(uploadId);
        if ("COMPLETE".equals(upload.status())) {
            return view(uploadId);
        }
        long uploaded = repository.uploadedBytes(uploadId);
        if (uploaded != upload.size()) {
            throw ApiException.badRequest("分块不完整：" + uploaded + "/" + upload.size());
        }
        repository.complete(uploadId);
        return view(uploadId);
    }

    public UploadView view(long uploadId) {
        return repository.view(require(uploadId));
    }

    public List<UploadPart> parts(UploadRecord upload) {
        return repository.parts(upload.id());
    }

    public byte[] readPart(UploadPart part) {
        return staging.get(part.objectKey());
    }

    public UploadRecord require(long uploadId) {
        UploadRecord upload = repository.find(uploadId);
        if (upload == null) {
            throw ApiException.notFound("上传不存在");
        }
        return upload;
    }

    public int cleanup(int retentionDays) {
        Instant cutoff = Instant.now().minusSeconds(retentionDays * 86400L);
        int removed = 0;
        for (UploadRecord upload : repository.stale(cutoff)) {
            staging.removePrefix(upload.objectPrefix());
            repository.delete(upload.id());
            removed++;
        }
        return removed;
    }

    private String validateMode(String value) {
        String mode = value == null || value.isBlank() ? "0644" : value.trim();
        if (mode.startsWith("0o")) {
            mode = mode.substring(2);
        }
        if (!mode.matches("[0-7]{3,4}")) {
            throw ApiException.badRequest("mode 必须是 0644 形式的八进制权限");
        }
        int parsed;
        try {
            parsed = Integer.parseInt(mode, 8);
        } catch (NumberFormatException exception) {
            throw ApiException.badRequest("mode 格式不合法");
        }
        if (parsed > 0777) {
            throw ApiException.badRequest("mode 不能包含 setuid、setgid 或 sticky 位");
        }
        return String.format("%04o", parsed);
    }

    private String sha256Hex(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (Exception exception) {
            throw new IllegalStateException("无法计算分块摘要", exception);
        }
    }
}
