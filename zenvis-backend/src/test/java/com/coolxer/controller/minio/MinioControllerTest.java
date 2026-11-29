package com.coolxer.controller.minio;

import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.configuration.minio.MinioGenericBucketPolicy;
import com.coolxer.configuration.minio.MinioProperties;
import com.coolxer.model.base.vo.ResponseWrap;
import com.coolxer.model.core.vo.MinioFileVo;
import com.coolxer.model.core.vo.MinioItemVo;
import com.coolxer.service.core.MinioService;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MinioControllerTest {

    @Test
    void uploadAllowsConfiguredBusinessBucketAndReturnsBucketAwareDownloadUrl() {
        MinioService minioService = mock(MinioService.class);
        MinioProperties properties = new MinioProperties();
        MinioController controller = controller(minioService, properties);
        MockMultipartFile file = new MockMultipartFile(
                "file", "a.txt", "text/plain", "content".getBytes());
        when(minioService.bucketExists("denoise-attachments")).thenReturn(true);
        when(minioService.uploadFile(any(), eq("denoise-attachments"), eq("denoise/1002")))
                .thenReturn("denoise/1002/a.txt");

        ResponseWrap<MinioFileVo> response = controller.upload(file, "denoise-attachments", "denoise/1002");

        assertThat(response.getData().getUrl())
                .isEqualTo("/api/v1/minio/download?objectName=denoise%2F1002%2Fa.txt&bucket=denoise-attachments");
    }

    @Test
    void blankBucketFallsBackToDefaultBucket() {
        MinioService minioService = mock(MinioService.class);
        MinioProperties properties = new MinioProperties();
        MinioController controller = controller(minioService, properties);
        MockMultipartFile file = new MockMultipartFile(
                "file", "a.txt", "text/plain", "content".getBytes());
        when(minioService.uploadFile(any(), eq("zenvis-attachments"), eq("prefix")))
                .thenReturn("prefix/a.txt");

        controller.upload(file, null, "prefix");

        verify(minioService).uploadFile(any(), eq("zenvis-attachments"), eq("prefix"));
    }

    @Test
    void deniedBucketTakesPrecedenceOverWildcard() {
        MinioService minioService = mock(MinioService.class);
        MinioProperties properties = new MinioProperties();
        properties.getGeneric().setDeniedBuckets(Set.of("denoise-attachments"));
        MinioController controller = controller(minioService, properties);

        assertThatThrownBy(() -> controller.download("denoise/1002/a.txt", "denoise-attachments"))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getCode())
                        .isEqualTo(ResultCodeEnum.NO_AUTHORITY.getCode()))
                .hasMessageContaining("禁止访问存储桶");
        verify(minioService, never()).downloadFile(anyString(), anyString());
    }

    @Test
    void explicitAllowListRejectsUnlistedBucket() {
        MinioService minioService = mock(MinioService.class);
        MinioProperties properties = new MinioProperties();
        properties.getGeneric().setDownloadBuckets(Set.of("zenvis-attachments"));
        MinioController controller = controller(minioService, properties);

        assertThatThrownBy(() -> controller.download("denoise/1002/a.txt", "denoise-attachments"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("不允许访问存储桶");
    }

    @Test
    void downloadAllowsBusinessBucketAndRejectsInvalidObjectKey() {
        MinioService minioService = mock(MinioService.class);
        MinioController controller = controller(minioService, new MinioProperties());
        when(minioService.isFile("denoise/1002/a.txt", "denoise-attachments")).thenReturn(true);
        when(minioService.downloadFile("denoise/1002/a.txt", "denoise-attachments"))
                .thenReturn(new ByteArrayInputStream("content".getBytes()));
        when(minioService.getFileSize("denoise/1002/a.txt", "denoise-attachments"))
                .thenReturn(7L);

        ResponseEntity<Resource> response =
                controller.download("denoise/1002/a.txt", "denoise-attachments");

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getHeaders().getContentLength()).isEqualTo(7L);
        assertThatThrownBy(() -> controller.download("../etc/passwd", "denoise-attachments"))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getCode())
                        .isEqualTo(ResultCodeEnum.FILE_NAME_INVALID.getCode()));
    }

    @Test
    void listAndDeleteUseRequestedBucket() {
        MinioService minioService = mock(MinioService.class);
        MinioController controller = controller(minioService, new MinioProperties());
        when(minioService.listDirectory("denoise/1002", "denoise-attachments"))
                .thenReturn(List.of());

        ResponseWrap<List<MinioItemVo>> response =
                controller.list("denoise/1002", "denoise-attachments");
        controller.delete("denoise/1002/a.txt", "denoise-attachments");

        assertThat(response.getData()).isEmpty();
        verify(minioService).listDirectory("denoise/1002", "denoise-attachments");
        verify(minioService).deleteFile("denoise/1002/a.txt", "denoise-attachments");
    }

    @Test
    void uploadRejectsMissingBucketWhenAutoCreateDisabled() {
        MinioService minioService = mock(MinioService.class);
        MinioController controller = controller(minioService, new MinioProperties());
        MockMultipartFile file = new MockMultipartFile(
                "file", "a.txt", "text/plain", "content".getBytes());
        when(minioService.bucketExists("denoise-attachments")).thenReturn(false);

        assertThatThrownBy(() -> controller.upload(file, "denoise-attachments", "prefix"))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getCode())
                        .isEqualTo(ResultCodeEnum.FILE_WRITE_FAIL.getCode()))
                .hasMessageContaining("存储桶不存在");
        verify(minioService, never()).uploadFile(any(), anyString(), anyString());
    }

    @Test
    void uploadSkipsBucketExistenceCheckWhenAutoCreateEnabled() {
        MinioService minioService = mock(MinioService.class);
        MinioProperties properties = new MinioProperties();
        properties.getGeneric().setAutoCreateBuckets(true);
        MinioController controller = controller(minioService, properties);
        MockMultipartFile file = new MockMultipartFile(
                "file", "a.txt", "text/plain", "content".getBytes());
        when(minioService.uploadFile(any(), eq("denoise-attachments"), eq("prefix")))
                .thenReturn("prefix/a.txt");

        controller.upload(file, "denoise-attachments", "prefix");

        verify(minioService, never()).bucketExists(anyString());
        verify(minioService).uploadFile(any(), eq("denoise-attachments"), eq("prefix"));
    }

    @Test
    void missingObjectReturnsNotFound() {
        MinioService minioService = mock(MinioService.class);
        MinioController controller = controller(minioService, new MinioProperties());

        ResponseEntity<Resource> response =
                controller.download("denoise/1002/missing.txt", "denoise-attachments");

        assertThat(response.getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void unsafeObjectKeysAndListPrefixesAreRejected() {
        MinioService minioService = mock(MinioService.class);
        MinioController controller = controller(minioService, new MinioProperties());

        for (String objectKey : List.of("/abs/path", "a\\b", "a/../b", "a//b")) {
            assertThatThrownBy(() -> controller.download(objectKey, "denoise-attachments"))
                    .as(objectKey)
                    .isInstanceOf(ApiException.class)
                    .satisfies(error -> assertThat(((ApiException) error).getCode())
                            .isEqualTo(ResultCodeEnum.FILE_NAME_INVALID.getCode()));
            assertThatThrownBy(() -> controller.delete(objectKey, "denoise-attachments"))
                    .as(objectKey)
                    .isInstanceOf(ApiException.class);
            assertThatThrownBy(() -> controller.list(objectKey, "denoise-attachments"))
                    .as(objectKey)
                    .isInstanceOf(ApiException.class);
        }
        verify(minioService, never()).downloadFile(anyString(), anyString());
        verify(minioService, never()).deleteFile(anyString(), anyString());
        verify(minioService, never()).listDirectory(anyString(), anyString());
    }

    private MinioController controller(MinioService minioService, MinioProperties properties) {
        return new MinioController(minioService, new MinioGenericBucketPolicy(properties), properties);
    }
}
