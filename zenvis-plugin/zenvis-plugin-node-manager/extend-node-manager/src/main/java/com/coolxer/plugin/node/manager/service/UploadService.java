package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.api.ApiException;
import com.coolxer.plugin.node.manager.model.ApiModels.FileCompletePart;
import com.coolxer.plugin.node.manager.model.ApiModels.FileCompleteRequest;
import com.coolxer.plugin.node.manager.model.ApiModels.FileStartView;
import com.coolxer.plugin.node.manager.model.ApiModels.UploadView;
import com.coolxer.plugin.node.manager.repository.UploadRepository;
import com.coolxer.plugin.node.manager.repository.UploadRepository.UploadPart;
import com.coolxer.plugin.node.manager.repository.UploadRepository.UploadRecord;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

@Service
public class UploadService {

    private final UploadRepository repository;
    private final MinioFileStorageService storage;
    private final SettingsService settings;

    public UploadService(UploadRepository repository, MinioFileStorageService storage, SettingsService settings) {
        this.repository = repository;
        this.storage = storage;
        this.settings = settings;
    }

    public FileStartView start(String filename, String operator) {
        String fileName = sanitizeFileName(filename);
        int chunkSize = settings.chunkBytes();
        long id = repository.create(fileName, "0644", false, chunkSize, operator);
        UploadRecord file = require(id);
        return new FileStartView(String.valueOf(file.id()), file.fileUid(), chunkSize);
    }

    public UploadView putPart(long fileId, int partNo, long partSize, String sha256, byte[] body) {
        if (!storage.available()) {
            throw ApiException.unavailable("平台未配置 MinIO，无法保存任务文件");
        }
        UploadRecord file = require(fileId);
        if (!"UPLOADING".equals(file.status())) {
            throw ApiException.conflict("文件上传已完成或已中止");
        }
        if (partNo <= 0) {
            throw ApiException.badRequest("partNumber 必须从 1 开始");
        }
        if (body == null || body.length == 0) {
            throw ApiException.badRequest("文件分块不能为空");
        }
        if (partSize > 0 && body.length != partSize) {
            throw ApiException.badRequest("partSize 与实际分块大小不一致");
        }
        if (body.length > file.chunkSize()) {
            throw ApiException.badRequest("文件分块超过 " + file.chunkSize() + " 字节");
        }
        long offset = (long) (partNo - 1) * file.chunkSize();
        if (offset + body.length > settings.maxFileBytes()) {
            throw ApiException.badRequest("文件大小不能超过 " + settings.maxFileBytes() + " 字节");
        }
        String actual = sha256Hex(body);
        String expected = sha256 == null ? "" : sha256.trim().toLowerCase();
        if (!expected.isBlank() && !actual.equals(expected)) {
            throw ApiException.badRequest("文件分块 SHA-256 校验失败");
        }
        UploadPart existing = repository.part(fileId, partNo);
        if (existing != null) {
            if (existing.offset() == offset && existing.size() == body.length
                    && actual.equalsIgnoreCase(existing.sha256())) {
                return repository.view(file);
            }
            throw ApiException.conflict("该分块已存在且内容不一致");
        }
        String objectKey = file.objectPrefix() + String.format("%06d", partNo);
        storage.put(objectKey, body);
        try {
            repository.addPart(fileId, partNo, offset, body.length, actual, objectKey);
        } catch (RuntimeException exception) {
            if (!(exception instanceof ApiException conflict)
                    || conflict.getStatus().value() != 409) {
                storage.removePrefix(objectKey);
            }
            throw exception;
        }
        return repository.view(file);
    }

    public UploadView complete(long fileId, FileCompleteRequest request) {
        UploadRecord file = require(fileId);
        if ("READY".equals(file.status())) {
            return repository.view(file);
        }
        if (!"UPLOADING".equals(file.status())) {
            throw ApiException.conflict("文件上传状态不允许完成");
        }
        List<UploadPart> parts = repository.parts(fileId);
        if (parts.isEmpty()) {
            throw ApiException.badRequest("文件没有已上传分块");
        }
        for (int index = 0; index < parts.size(); index++) {
            UploadPart part = parts.get(index);
            if (part.partNo() != index + 1) {
                throw ApiException.badRequest("文件分块不连续，缺少第 " + (index + 1) + " 块");
            }
            if (part.offset() != (long) index * file.chunkSize()) {
                throw ApiException.badRequest("文件分块偏移不连续");
            }
        }
        List<FileCompletePart> completedParts = request == null || request.partList() == null
                ? List.of() : request.partList();
        if (!completedParts.isEmpty()) {
            if (completedParts.size() != parts.size()) {
                throw ApiException.badRequest("完成清单与已上传分块数量不一致");
            }
            Map<Integer, String> hashes = completedParts.stream()
                    .filter(part -> part.eTag() != null && !part.eTag().isBlank())
                    .collect(java.util.stream.Collectors.toMap(FileCompletePart::partNumber,
                            part -> part.eTag().trim().toLowerCase(), (left, right) -> left));
            for (UploadPart part : parts) {
                String hash = hashes.get(part.partNo());
                if (hash != null && !hash.equalsIgnoreCase(part.sha256())) {
                    throw ApiException.badRequest("完成清单中的分块校验值不一致");
                }
            }
        }
        long size = parts.stream().mapToLong(UploadPart::size).sum();
        if (size <= 0) {
            throw ApiException.badRequest("文件大小必须大于 0");
        }
        if (size > settings.maxFileBytes()) {
            throw ApiException.badRequest("文件大小不能超过 " + settings.maxFileBytes() + " 字节");
        }
        repository.complete(fileId, size);
        return repository.view(require(fileId));
    }

    public UploadView view(long fileId) {
        return repository.view(require(fileId));
    }

    public UploadRecord require(long fileId) {
        UploadRecord file = repository.find(fileId);
        if (file == null) {
            throw ApiException.notFound("任务文件不存在");
        }
        return file;
    }

    public UploadRecord requireReady(long fileId) {
        UploadRecord file = require(fileId);
        if (!"READY".equals(file.status())) {
            throw ApiException.badRequest("任务文件尚未完成上传");
        }
        return file;
    }

    public void attach(long fileId, String ownerTaskUid) {
        UploadRecord file = requireReady(fileId);
        if (file.ownerTaskUid() != null && !file.ownerTaskUid().equals(ownerTaskUid)) {
            throw ApiException.conflict("任务文件已归属其他任务");
        }
        repository.attach(fileId, ownerTaskUid);
    }

    public byte[] readPart(UploadPart part) {
        return storage.get(part.objectKey());
    }

    public void delete(long fileId) {
        UploadRecord file = repository.find(fileId);
        if (file == null) {
            return;
        }
        storage.removePrefix(file.objectPrefix());
        repository.delete(fileId);
    }

    public int cleanupUnattached(int retentionHours) {
        Instant cutoff = Instant.now().minusSeconds(Math.max(1, retentionHours) * 3600L);
        int removed = 0;
        for (UploadRecord file : repository.staleUnattached(cutoff)) {
            storage.removePrefix(file.objectPrefix());
            repository.delete(file.id());
            removed++;
        }
        return removed;
    }

    public String sanitizeFileName(String value) {
        if (value == null || value.isBlank()) {
            throw ApiException.badRequest("filename 不能为空");
        }
        String fileName = value.trim();
        if (fileName.contains("/") || fileName.contains("\\") || fileName.contains("..")) {
            throw ApiException.badRequest("filename 不能包含路径");
        }
        if (fileName.length() > 255) {
            throw ApiException.badRequest("filename 不能超过 255 个字符");
        }
        return fileName;
    }

    public String validateMode(String value) {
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
            throw new IllegalStateException("无法计算文件分块摘要", exception);
        }
    }
}
