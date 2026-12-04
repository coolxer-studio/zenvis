package com.coolxer.controller.system;

import com.coolxer.commons.enums.NotificationSeverity;
import com.coolxer.model.base.vo.ResponseWrap;
import com.coolxer.model.system.dto.NotificationSendDto;
import com.coolxer.model.system.vo.NotificationMessageVo;
import com.coolxer.service.notification.NotificationAccessService;
import com.coolxer.service.notification.NotificationService;
import com.coolxer.service.notification.NotificationSourceService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationControllerTest {

    private NotificationController controller;
    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        NotificationSourceService sourceService = mock(NotificationSourceService.class);
        notificationService = mock(NotificationService.class);
        NotificationAccessService accessService = mock(NotificationAccessService.class);
        controller = new NotificationController(sourceService, notificationService, accessService);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestedSessionId()).thenReturn(null);
        controller.request = request;
    }

    @Test
    void getSendParsesQueryFieldsAndDelegates() {
        when(notificationService.send(any())).thenReturn(null);

        ResponseWrap<NotificationMessageVo> response = controller.messageSendByTemplate(
                5, "磁盘告警", "**使用率 95%**", "warning",
                "{\"id\":\"42\",\"nested\":1}", null, null);

        ArgumentCaptor<NotificationSendDto> captor = ArgumentCaptor.forClass(NotificationSendDto.class);
        verify(notificationService).send(captor.capture());
        NotificationSendDto dto = captor.getValue();
        assertThat(response.getStatus()).isZero();
        assertThat(dto.getSourceId()).isEqualTo(5);
        assertThat(dto.getTitle()).isEqualTo("磁盘告警");
        assertThat(dto.getContent()).isEqualTo("**使用率 95%**");
        assertThat(dto.getSeverity()).isEqualTo(NotificationSeverity.WARNING);
        assertThat(dto.getVariables())
                .containsEntry("id", "42")
                .containsEntry("nested", "1");
    }

    @Test
    void getSendDefaultsSeverityToInfo() {
        when(notificationService.send(any())).thenReturn(null);

        controller.messageSendByTemplate(5, "标题", "正文", null, null, null, null);

        ArgumentCaptor<NotificationSendDto> captor = ArgumentCaptor.forClass(NotificationSendDto.class);
        verify(notificationService).send(captor.capture());
        assertThat(captor.getValue().getSeverity()).isEqualTo(NotificationSeverity.INFO);
        assertThat(captor.getValue().getVariables()).isEmpty();
    }

    @Test
    void getSendRejectsInvalidSeverity() {
        ResponseWrap<NotificationMessageVo> response = controller.messageSendByTemplate(
                5, "标题", "正文", "URGENT", null, null, null);

        assertThat(response.getStatus()).isNotZero();
        assertThat(response.getMsg()).contains("严重级别");
    }

    @Test
    void getSendRejectsInvalidVariables() {
        ResponseWrap<NotificationMessageVo> response = controller.messageSendByTemplate(
                5, "标题", "正文", null, "not-json", null, null);

        assertThat(response.getStatus()).isNotZero();
        assertThat(response.getMsg()).contains("variables");
    }
}
