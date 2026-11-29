package com.coolxer.configuration.minio;

import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * 通用 MinIO 接口的 Bucket 访问策略。
 */
@Component
@RequiredArgsConstructor
public class MinioGenericBucketPolicy {

    private static final String ANY_BUCKET = "*";
    private static final Pattern BUCKET_NAME_PATTERN =
            Pattern.compile("^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$");

    private final MinioProperties minioProperties;

    public String resolve(MinioGenericOperation operation, String requestedBucket) {
        String bucket = StringUtils.defaultIfBlank(requestedBucket, minioProperties.getBucketName());
        validateBucketName(bucket);
        if (matches(deniedBuckets(), bucket)) {
            throw noAuthority("通用文件接口禁止访问存储桶: " + bucket);
        }
        if (!matches(allowedBuckets(operation), bucket)) {
            throw noAuthority("通用文件接口不允许访问存储桶: " + bucket);
        }
        return bucket;
    }

    public boolean autoCreateBuckets() {
        MinioProperties.Generic generic = generic();
        return generic.isAutoCreateBuckets();
    }

    private Set<String> allowedBuckets(MinioGenericOperation operation) {
        MinioProperties.Generic generic = generic();
        return switch (operation) {
            case DOWNLOAD -> generic.getDownloadBuckets();
            case LIST -> generic.getListBuckets();
            case UPLOAD -> generic.getUploadBuckets();
            case DELETE -> generic.getDeleteBuckets();
        };
    }

    private Set<String> deniedBuckets() {
        return generic().getDeniedBuckets();
    }

    private MinioProperties.Generic generic() {
        MinioProperties.Generic generic = minioProperties.getGeneric();
        return generic == null ? new MinioProperties.Generic() : generic;
    }

    private boolean matches(Set<String> buckets, String bucket) {
        if (buckets == null || buckets.isEmpty()) {
            return false;
        }
        return buckets.stream()
                .filter(StringUtils::isNotBlank)
                .map(String::trim)
                .anyMatch(candidate -> ANY_BUCKET.equals(candidate) || candidate.equals(bucket));
    }

    private void validateBucketName(String bucket) {
        if (StringUtils.isBlank(bucket)
                || bucket.contains("..")
                || !BUCKET_NAME_PATTERN.matcher(bucket).matches()) {
            throw noAuthority("存储桶名称不合法: " + bucket);
        }
    }

    private ApiException noAuthority(String message) {
        return new ApiException(ResultCodeEnum.NO_AUTHORITY.getCode(), message);
    }
}
