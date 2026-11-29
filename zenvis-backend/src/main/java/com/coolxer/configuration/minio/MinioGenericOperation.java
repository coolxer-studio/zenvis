package com.coolxer.configuration.minio;

/**
 * 通用 MinIO 接口的操作类型，用于按操作匹配允许的 Bucket。
 */
public enum MinioGenericOperation {
    DOWNLOAD,
    LIST,
    UPLOAD,
    DELETE
}
