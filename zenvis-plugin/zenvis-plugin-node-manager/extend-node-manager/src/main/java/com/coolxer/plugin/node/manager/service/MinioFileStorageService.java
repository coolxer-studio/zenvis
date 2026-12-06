package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.api.ApiException;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.ListObjectsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.Result;
import io.minio.messages.Item;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

@Service
public class MinioFileStorageService {

    private static final Logger LOG = LoggerFactory.getLogger(MinioFileStorageService.class);

    private final ObjectProvider<MinioClient> clientProvider;
    private final SettingsService settings;
    private volatile boolean bucketChecked;

    public MinioFileStorageService(ObjectProvider<MinioClient> clientProvider, SettingsService settings) {
        this.clientProvider = clientProvider;
        this.settings = settings;
    }

    public boolean available() {
        return clientProvider.getIfAvailable() != null;
    }

    public void put(String key, byte[] data) {
        MinioClient client = requireClient();
        ensureBucket(client);
        try (InputStream stream = new java.io.ByteArrayInputStream(data)) {
            client.putObject(PutObjectArgs.builder()
                    .bucket(settings.bucket())
                    .object(key)
                    .stream(stream, data.length, -1)
                    .contentType("application/octet-stream")
                    .build());
        } catch (Exception exception) {
            LOG.warn("MinIO 分块写入失败: {}", exception.getMessage());
            throw ApiException.unavailable("任务文件存储服务当前不可用");
        }
    }

    public byte[] get(String key) {
        MinioClient client = requireClient();
        ensureBucket(client);
        try (InputStream stream = client.getObject(GetObjectArgs.builder()
                .bucket(settings.bucket())
                .object(key)
                .build());
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            stream.transferTo(output);
            return output.toByteArray();
        } catch (Exception exception) {
            LOG.warn("MinIO 分块读取失败: {}", exception.getMessage());
            throw ApiException.unavailable("任务文件存储服务当前不可用");
        }
    }

    public void removePrefix(String prefix) {
        MinioClient client = requireClient();
        try {
            Iterable<Result<Item>> items = client.listObjects(ListObjectsArgs.builder()
                    .bucket(settings.bucket())
                    .prefix(prefix)
                    .recursive(true)
                    .build());
            for (Result<Item> item : items) {
                client.removeObject(RemoveObjectArgs.builder()
                        .bucket(settings.bucket())
                        .object(item.get().objectName())
                        .build());
            }
        } catch (Exception exception) {
            LOG.warn("MinIO 任务文件清理失败 {}: {}", prefix, exception.getMessage());
        }
    }

    private MinioClient requireClient() {
        MinioClient client = clientProvider.getIfAvailable();
        if (client == null) {
            throw ApiException.unavailable("平台未配置 MinIO，无法使用文件下发");
        }
        return client;
    }

    private void ensureBucket(MinioClient client) {
        if (bucketChecked) {
            return;
        }
        synchronized (this) {
            if (bucketChecked) {
                return;
            }
            try {
                String bucket = settings.bucket();
                if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                    client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                }
                bucketChecked = true;
            } catch (Exception exception) {
                throw ApiException.unavailable("无法初始化任务文件桶: " + exception.getMessage());
            }
        }
    }
}
