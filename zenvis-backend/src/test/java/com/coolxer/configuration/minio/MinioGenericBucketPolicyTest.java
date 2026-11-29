package com.coolxer.configuration.minio;

import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinioGenericBucketPolicyTest {

    @Test
    void defaultPolicyAcceptsAnyValidBucket() {
        MinioProperties properties = new MinioProperties();
        MinioGenericBucketPolicy policy = new MinioGenericBucketPolicy(properties);

        assertThat(policy.resolve(MinioGenericOperation.DOWNLOAD, "denoise-attachments"))
                .isEqualTo("denoise-attachments");
        assertThat(policy.resolve(MinioGenericOperation.DOWNLOAD, null))
                .isEqualTo(MinioProperties.DEFAULT_BUCKET);
        assertThat(policy.autoCreateBuckets()).isFalse();
    }

    @Test
    void deniedBucketWinsOverWildcard() {
        MinioProperties properties = new MinioProperties();
        properties.getGeneric().setDeniedBuckets(Set.of("zenvis-chat"));
        MinioGenericBucketPolicy policy = new MinioGenericBucketPolicy(properties);

        assertThatThrownBy(() -> policy.resolve(MinioGenericOperation.DOWNLOAD, "zenvis-chat"))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getCode())
                        .isEqualTo(ResultCodeEnum.NO_AUTHORITY.getCode()));
    }

    @Test
    void operationSpecificAllowListIsApplied() {
        MinioProperties properties = new MinioProperties();
        properties.getGeneric().setDownloadBuckets(Set.of("denoise-attachments"));
        properties.getGeneric().setDeleteBuckets(Set.of("zenvis-attachments"));
        MinioGenericBucketPolicy policy = new MinioGenericBucketPolicy(properties);

        assertThat(policy.resolve(MinioGenericOperation.DOWNLOAD, "denoise-attachments"))
                .isEqualTo("denoise-attachments");
        assertThatThrownBy(() -> policy.resolve(MinioGenericOperation.DELETE, "denoise-attachments"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("不允许访问存储桶");
    }

    @Test
    void invalidBucketNamesAreRejected() {
        MinioGenericBucketPolicy policy = new MinioGenericBucketPolicy(new MinioProperties());

        for (String bucket : new String[]{"UPPER", "under_score", "a..b", "../bucket", "ab"}) {
            assertThatThrownBy(() -> policy.resolve(MinioGenericOperation.DOWNLOAD, bucket))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("存储桶名称不合法");
        }
    }

    @Test
    void autoCreateFlagIsExposedFromConfiguration() {
        MinioProperties properties = new MinioProperties();
        properties.getGeneric().setAutoCreateBuckets(true);

        assertThat(new MinioGenericBucketPolicy(properties).autoCreateBuckets()).isTrue();
    }
}
