package com.coolxer.service.workorder;

import com.coolxer.commons.constant.WorkOrderConstants;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.dao.mysql.entity.WorkOrderAttachment;
import com.coolxer.dao.mysql.repository.WorkOrderActionRepository;
import com.coolxer.dao.mysql.repository.WorkOrderAttachmentRepository;
import com.coolxer.service.core.MinioService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkOrderAttachmentServiceTest {

    private WorkOrderService workOrderService;
    private WorkOrderAccessService accessService;
    private WorkOrderAttachmentService service;
    private WorkOrderAttachmentRepository attachmentRepository;
    private MinioService minioService;
    private User user;

    @BeforeEach
    void setUp() {
        workOrderService = mock(WorkOrderService.class);
        accessService = mock(WorkOrderAccessService.class);
        attachmentRepository = mock(WorkOrderAttachmentRepository.class);
        minioService = mock(MinioService.class);
        service = new WorkOrderAttachmentService(
                workOrderService,
                accessService,
                attachmentRepository,
                mock(WorkOrderActionRepository.class),
                minioService);
        user = new User();
        user.setId(7);
        user.setName("申请人");
    }

    @Test
    void draftAttachmentUploadIsLimitedToApplicant() {
        WorkOrder ticket = new WorkOrder();
        ticket.setId(1);
        ticket.setApplicantId(99);
        ticket.setStatus(WorkOrderEnums.Status.DRAFT);
        when(workOrderService.requireTicket(1)).thenReturn(ticket);

        assertThatThrownBy(() -> service.upload(user, 1, null, null))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getCode())
                        .isEqualTo(ResultCodeEnum.NO_AUTHORITY.getCode()));
    }

    @Test
    void activeAttachmentUploadRequiresCommentPermission() {
        WorkOrder ticket = new WorkOrder();
        ticket.setId(1);
        ticket.setApplicantId(99);
        ticket.setStatus(WorkOrderEnums.Status.PENDING);
        when(workOrderService.requireTicket(1)).thenReturn(ticket);
        when(accessService.canComment(ticket, user)).thenReturn(false);

        assertThatThrownBy(() -> service.upload(user, 1, null, null))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getCode())
                        .isEqualTo(ResultCodeEnum.NO_AUTHORITY.getCode()));
    }

    @Test
    void terminalAttachmentUploadIsAlwaysRejected() {
        WorkOrder ticket = new WorkOrder();
        ticket.setId(1);
        ticket.setApplicantId(7);
        ticket.setStatus(WorkOrderEnums.Status.COMPLETED);
        when(workOrderService.requireTicket(1)).thenReturn(ticket);

        assertThatThrownBy(() -> service.upload(user, 1, null, null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("已结束工单不能上传附件");
    }

    @Test
    void temporaryUploadStoresAttachmentBeforeTicketExists() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "evidence.pdf", "application/pdf", "pdf-data".getBytes());
        when(attachmentRepository.saveAndFlush(any(WorkOrderAttachment.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        WorkOrderAttachment attachment = service.uploadTemporary(user, file);

        assertThat(attachment.getWorkOrderId())
                .isEqualTo(WorkOrderConstants.TEMP_ATTACHMENT_WORK_ORDER_ID);
        assertThat(attachment.getActionId()).isNull();
        assertThat(attachment.getUploaderId()).isEqualTo(7);
        assertThat(attachment.getFileName()).isEqualTo("evidence.pdf");
        assertThat(attachment.getObjectName()).startsWith("work-order/temp/7/");
        verify(minioService).uploadStream(
                anyString(), any(InputStream.class), anyLong(),
                eq("application/pdf"), isNull());
    }

    @Test
    void temporaryUploadRequiresCreatePermission() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "evidence.pdf", "application/pdf", "pdf-data".getBytes());
        doThrow(new ApiException(ResultCodeEnum.NO_AUTHORITY))
                .when(accessService).requireCreate(user);

        assertThatThrownBy(() -> service.uploadTemporary(user, file))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getCode())
                        .isEqualTo(ResultCodeEnum.NO_AUTHORITY.getCode()));
    }

    @Test
    void attachmentViewExposesStableUploadValueField() {
        WorkOrderAttachment attachment = new WorkOrderAttachment();
        attachment.setId(12);
        attachment.setWorkOrderId(1);
        attachment.setFileName("说明.pdf");

        assertThat(service.toView(attachment))
                .satisfies(view -> {
                    assertThat(view.getId()).isEqualTo(12);
                    assertThat(view.getAttachmentId()).isEqualTo(12);
                });
    }
}
