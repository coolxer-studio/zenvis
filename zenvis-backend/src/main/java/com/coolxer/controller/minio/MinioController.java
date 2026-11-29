package com.coolxer.controller.minio;

import com.coolxer.controller.BaseController;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.configuration.minio.MinioGenericBucketPolicy;
import com.coolxer.configuration.minio.MinioGenericOperation;
import com.coolxer.configuration.minio.MinioProperties;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.model.base.vo.ResponseWrap;
import com.coolxer.model.core.vo.MinioFileVo;
import com.coolxer.model.core.vo.MinioItemVo;
import com.coolxer.service.core.MinioService;
import com.coolxer.utils.StorageObjectKey;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.zip.GZIPOutputStream;

@Slf4j
@RestController
@RequestMapping("/api/v1/minio")
@RequiredArgsConstructor
@Tag(name = "MinIO 文件管理", description = "MinIO 文件上传、下载、删除接口")
public class MinioController extends BaseController {

    private final MinioService minioService;

    private final MinioGenericBucketPolicy bucketPolicy;

    private final MinioProperties minioProperties;

    @PostMapping("/upload")
    @Operation(summary = "文件上传", description = "上传文件到 MinIO 对象存储，支持指定 bucket 和路径，文件名按对象键规则清洗")
    public ResponseWrap<MinioFileVo> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "bucket", required = false) String bucket,
            @RequestParam(value = "path", required = false) String path) {
        String resolvedBucket = bucketPolicy.resolve(MinioGenericOperation.UPLOAD, bucket);
        audit("upload", resolvedBucket, path, "start");
        if (!resolvedBucket.equals(minioProperties.getBucketName())
                && !bucketPolicy.autoCreateBuckets()
                && !minioService.bucketExists(resolvedBucket)) {
            audit("upload", resolvedBucket, path, "bucket_missing");
            throw new ApiException(ResultCodeEnum.FILE_WRITE_FAIL.getCode(),
                    "存储桶不存在: " + resolvedBucket);
        }
        String objectName;
        try {
            objectName = minioService.uploadFile(file, resolvedBucket, path);
        } catch (RuntimeException e) {
            audit("upload", resolvedBucket, path, "failed");
            throw e;
        }
        String fileName = StorageObjectKey.sanitizeFileName(file.getOriginalFilename());
        long size = file.getSize();
        StringBuilder downloadUrl = new StringBuilder("/api/v1/minio/download?objectName=")
                .append(URLEncoder.encode(objectName, StandardCharsets.UTF_8));
        if (!resolvedBucket.equals(minioProperties.getBucketName())) {
            downloadUrl.append("&bucket=")
                    .append(URLEncoder.encode(resolvedBucket, StandardCharsets.UTF_8));
        }

        MinioFileVo vo = MinioFileVo.builder()
                .objectName(objectName)
                .fileName(fileName)
                .size(size)
                .url(downloadUrl.toString())
                .build();
        audit("upload", resolvedBucket, objectName, "success");
        return ResponseWrap.success(vo);
    }

    @GetMapping("/download")
    @Operation(summary = "文件下载", description = "从 MinIO 下载文件，GET 请求。如果路径为目录则压缩为 tar.gz 下载")
    public ResponseEntity<Resource> download(
            @RequestParam("objectName") String objectName,
            @RequestParam(value = "bucket", required = false) String bucket) {
        String resolvedBucket = bucketPolicy.resolve(MinioGenericOperation.DOWNLOAD, bucket);
        validateObjectKey(objectName, true);
        audit("download", resolvedBucket, objectName, "start");
        try {
            if (minioService.isFile(objectName, resolvedBucket)) {
                return downloadSingleFile(objectName, resolvedBucket);
            } else if (minioService.isDirectory(objectName, resolvedBucket)) {
                return downloadDirectoryAsTar(objectName, resolvedBucket);
            } else {
                audit("download", resolvedBucket, objectName, "not_found");
                return ResponseEntity.notFound().build();
            }
        } catch (Exception e) {
            audit("download", resolvedBucket, objectName, "failed");
            log.error("Download failed: {}", e.getMessage(), e);
            return ResponseEntity.notFound().build();
        }
    }

    private ResponseEntity<Resource> downloadSingleFile(String objectName, String bucket) {
        audit("download", bucket, objectName, "success");
        InputStream inputStream = minioService.downloadFile(objectName, bucket);
        long fileSize = minioService.getFileSize(objectName, bucket);

        String fileName = objectName;
        int lastSlash = objectName.lastIndexOf('/');
        if (lastSlash >= 0 && lastSlash < objectName.length() - 1) {
            fileName = objectName.substring(lastSlash + 1);
        }

        String encodedFileName = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(fileSize)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + encodedFileName + "\"; filename*=UTF-8''" + encodedFileName)
                .body(new InputStreamResource(inputStream));
    }

    private ResponseEntity<Resource> downloadDirectoryAsTar(String objectName, String bucket) {
        String dirPrefix = objectName.endsWith("/") ? objectName.substring(0, objectName.length() - 1) : objectName;
        List<String> objectNames = minioService.listObjects(dirPrefix, bucket);

        if (objectNames.isEmpty()) {
            audit("download", bucket, objectName, "not_found");
            return ResponseEntity.notFound().build();
        }
        audit("download", bucket, objectName, "success");

        String dirName = dirPrefix;
        int lastSlash = dirPrefix.lastIndexOf('/');
        if (lastSlash >= 0 && lastSlash < dirPrefix.length() - 1) {
            dirName = dirPrefix.substring(lastSlash + 1);
        }
        String archiveName = dirName + ".tar.gz";
        String encodedArchiveName = URLEncoder.encode(archiveName, StandardCharsets.UTF_8).replace("+", "%20");

        PipedInputStream pis = new PipedInputStream(8192);
        try {
            PipedOutputStream pos = new PipedOutputStream(pis);
            Thread tarThread = new Thread(() -> {
                try (TarArchiveOutputStream taos = new TarArchiveOutputStream(
                        new GZIPOutputStream(pos))) {
                    taos.setLongFileMode(TarArchiveOutputStream.LONGFILE_GNU);
                    for (String obj : objectNames) {
                        if (obj.length() <= dirPrefix.length() + 1) {
                            continue;
                        }
                        String entryName = obj.substring(dirPrefix.length() + 1);
                        if (!isSafeTarEntry(entryName)) {
                            log.warn("Skip unsafe tar entry: bucket={}, object={}", bucket, obj);
                            continue;
                        }
                        InputStream objStream = minioService.downloadFile(obj, bucket);
                        long size = minioService.getFileSize(obj, bucket);
                        TarArchiveEntry entry = new TarArchiveEntry(entryName);
                        entry.setSize(size);
                        taos.putArchiveEntry(entry);
                        try (objStream) {
                            objStream.transferTo(taos);
                        }
                        taos.closeArchiveEntry();
                    }
                } catch (Exception e) {
                    log.error("Failed to create tar.gz: {}", e.getMessage(), e);
                }
            });
            tarThread.setDaemon(true);
            tarThread.start();

            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=\"" + encodedArchiveName + "\"; filename*=UTF-8''" + encodedArchiveName)
                    .body(new InputStreamResource(pis));
        } catch (IOException e) {
            log.error("Failed to setup tar.gz stream: {}", e.getMessage(), e);
            return ResponseEntity.internalServerError().build();
        }
    }

    private boolean isSafeTarEntry(String entryName) {
        try {
            StorageObjectKey.validate(entryName);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @GetMapping("/list")
    @Operation(summary = "列出目录内容", description = "获取指定目录下的子目录和文件列表（非递归）")
    public ResponseWrap<List<MinioItemVo>> list(
            @RequestParam(value = "path", required = false, defaultValue = "") String path,
            @RequestParam(value = "bucket", required = false) String bucket) {
        String resolvedBucket = bucketPolicy.resolve(MinioGenericOperation.LIST, bucket);
        validatePrefix(path);
        audit("list", resolvedBucket, path, "start");
        List<Map<String, Object>> items;
        try {
            items = minioService.listDirectory(path, resolvedBucket);
        } catch (RuntimeException e) {
            audit("list", resolvedBucket, path, "failed");
            throw e;
        }
        List<MinioItemVo> voList = items.stream().map(item -> {
            MinioItemVo vo = MinioItemVo.builder()
                    .name((String) item.get("name"))
                    .path((String) item.get("path"))
                    .type((String) item.get("type"))
                    .build();
            if ("file".equals(item.get("type"))) {
                vo.setSize(item.get("size") != null ? ((Number) item.get("size")).longValue() : null);
                vo.setLastModified(item.get("lastModified") != null ? ((Number) item.get("lastModified")).longValue() : null);
            }
            return vo;
        }).collect(Collectors.toList());
        audit("list", resolvedBucket, path, "success");
        return ResponseWrap.success(voList);
    }

    @DeleteMapping
    @Operation(summary = "文件删除", description = "从 MinIO 删除指定文件")
    public ResponseWrap<Void> delete(
            @RequestParam("objectName") String objectName,
            @RequestParam(value = "bucket", required = false) String bucket) {
        String resolvedBucket = bucketPolicy.resolve(MinioGenericOperation.DELETE, bucket);
        validateObjectKey(objectName, false);
        audit("delete", resolvedBucket, objectName, "start");
        try {
            minioService.deleteFile(objectName, resolvedBucket);
        } catch (RuntimeException e) {
            audit("delete", resolvedBucket, objectName, "failed");
            throw e;
        }
        audit("delete", resolvedBucket, objectName, "success");
        return ResponseWrap.success();
    }

    private void validateObjectKey(String objectName, boolean allowTrailingSlash) {
        String candidate = objectName;
        if (allowTrailingSlash && StringUtils.endsWith(candidate, "/")) {
            candidate = candidate.substring(0, candidate.length() - 1);
        }
        try {
            StorageObjectKey.validate(candidate);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ResultCodeEnum.FILE_NAME_INVALID.getCode(), "对象键不合法");
        }
    }

    private void validatePrefix(String path) {
        if (StringUtils.isBlank(path) || "/".equals(path)) {
            return;
        }
        validateObjectKey(path, true);
    }

    private void audit(String operation, String bucket, String objectName, String result) {
        log.info("MinIO generic access: operation={}, user={}, bucket={}, object={}, result={}",
                operation, auditUser(), bucket, objectName, result);
    }

    private String auditUser() {
        try {
            User user = getSessionUser();
            return user == null ? "unknown" : String.valueOf(user.getId());
        } catch (RuntimeException e) {
            return "unknown";
        }
    }
}
