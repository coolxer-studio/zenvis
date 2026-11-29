package com.coolxer.service.core.impl;

import com.coolxer.configuration.minio.MinioProperties;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MinioServiceImplTest {

    @Test
    void startupCreatesDefaultAndFourBusinessBuckets() throws Exception {
        MinioClient client = mock(MinioClient.class);
        when(client.bucketExists(any())).thenReturn(false);
        MinioServiceImpl service = new MinioServiceImpl(client, new MinioProperties());

        service.init();

        ArgumentCaptor<MakeBucketArgs> buckets = ArgumentCaptor.forClass(MakeBucketArgs.class);
        verify(client, times(5)).makeBucket(buckets.capture());
        assertThat(buckets.getAllValues())
                .extracting(MakeBucketArgs::bucket)
                .containsExactlyInAnyOrder(
                        "zenvis-attachments", "zenvis-rag", "zenvis-chat",
                        "zenvis-plugins", "zenvis-reports");
    }

    @Test
    void startupRejectsDuplicateBusinessBucketsBeforeTouchingMinio() {
        MinioProperties properties = new MinioProperties();
        properties.getBuckets().setChat("zenvis-rag");
        MinioClient client = mock(MinioClient.class);
        MinioServiceImpl service = new MinioServiceImpl(client, properties);

        assertThatThrownBy(service::init)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("不能为空且必须互不相同");
        verifyNoInteractions(client);
    }

    @Test
    void uploadSanitizesFileNameAndValidatesPathSegments() throws Exception {
        MinioClient client = mock(MinioClient.class);
        MinioServiceImpl service = new MinioServiceImpl(client, new MinioProperties());
        when(client.bucketExists(any())).thenReturn(true);
        MockMultipartFile file = new MockMultipartFile(
                "file", "../../report.txt", "text/plain", "content".getBytes(StandardCharsets.UTF_8));

        String objectName = service.uploadFile(file, "denoise-attachments", "denoise/1002");

        ArgumentCaptor<PutObjectArgs> args = ArgumentCaptor.forClass(PutObjectArgs.class);
        verify(client).putObject(args.capture());
        assertThat(objectName).isEqualTo("denoise/1002/report.txt");
        assertThat(args.getValue().object()).isEqualTo("denoise/1002/report.txt");
    }

    @Test
    void uploadRejectsTraversalPathBeforeWritingObject() throws Exception {
        MinioClient client = mock(MinioClient.class);
        MinioServiceImpl service = new MinioServiceImpl(client, new MinioProperties());
        when(client.bucketExists(any())).thenReturn(true);
        MockMultipartFile file = new MockMultipartFile(
                "file", "report.txt", "text/plain", "content".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.uploadFile(file, "denoise-attachments", "denoise/../secret"))
                .isInstanceOf(com.coolxer.commons.exception.ApiException.class)
                .hasMessageContaining("上传路径不合法");
        verify(client, never()).putObject(any(PutObjectArgs.class));
    }

    @Test
    void uploadPreservesSafeNestedRelativeFileName() throws Exception {
        MinioClient client = mock(MinioClient.class);
        MinioServiceImpl service = new MinioServiceImpl(client, new MinioProperties());
        when(client.bucketExists(any())).thenReturn(true);
        MockMultipartFile file = new MockMultipartFile(
                "file", "sub/dir/report.md", "text/markdown", "content".getBytes(StandardCharsets.UTF_8));

        String objectName = service.uploadFile(file, "zenvis-rag", "rag/datasets/1");

        assertThat(objectName).isEqualTo("rag/datasets/1/sub/dir/report.md");
    }

    @Test
    void uploadRejectsUnsafeFileNameWithoutPath() throws Exception {
        MinioClient client = mock(MinioClient.class);
        MinioServiceImpl service = new MinioServiceImpl(client, new MinioProperties());
        when(client.bucketExists(any())).thenReturn(true);
        MockMultipartFile file = new MockMultipartFile(
                "file", "report..txt", "text/plain", "content".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.uploadFile(file, "denoise-attachments", null))
                .isInstanceOf(com.coolxer.commons.exception.ApiException.class)
                .hasMessageContaining("对象键不合法");
        verify(client, never()).putObject(any(PutObjectArgs.class));
    }
}
