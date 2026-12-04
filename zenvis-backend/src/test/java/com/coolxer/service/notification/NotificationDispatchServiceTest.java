package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.commons.enums.NotificationMessageStatus;
import com.coolxer.commons.enums.NotificationSeverity;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.entity.NotificationSource;
import com.coolxer.dao.mysql.repository.NotificationMessageRepository;
import com.coolxer.dao.mysql.repository.NotificationSourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationDispatchServiceTest {

    private NotificationMessageRepository messageRepository;
    private NotificationSourceRepository sourceRepository;
    private NotificationSourceService sourceService;
    private NotificationChannelService channelService;
    private NotificationDispatchService service;

    @BeforeEach
    void setUp() {
        messageRepository = mock(NotificationMessageRepository.class);
        sourceRepository = mock(NotificationSourceRepository.class);
        sourceService = mock(NotificationSourceService.class);
        channelService = mock(NotificationChannelService.class);
        service = new NotificationDispatchService(messageRepository, sourceRepository,
                sourceService, channelService, mock(NotificationChannelConfig.class),
                new NotificationErrorSanitizer(), "30,120,600");
    }

    @Test
    void marksSuccessAfterDelivery() {
        NotificationMessage message = message(NotificationMessageStatus.SENDING, 1, 3);
        NotificationSource source = source(true);
        stubMessageAndSource(message, source);

        service.deliverClaimed(100);

        assertThat(message.getStatus()).isEqualTo(NotificationMessageStatus.SUCCESS);
        assertThat(message.getSentAt()).isNotNull();
        assertThat(message.getFinishedAt()).isNotNull();
        assertThat(message.getNextRetryAt()).isNull();
        verify(messageRepository).save(message);
    }

    @Test
    void schedulesRetryOnFailure() {
        NotificationMessage message = message(NotificationMessageStatus.SENDING, 1, 3);
        NotificationSource source = source(true);
        stubMessageAndSource(message, source);
        doThrow(new RuntimeException("smtp down"))
                .when(channelService).send(eq(source), any(), eq(message));

        service.deliverClaimed(100);

        assertThat(message.getStatus()).isEqualTo(NotificationMessageStatus.RETRY_WAIT);
        assertThat(message.getNextRetryAt()).isAfter(new Date());
        assertThat(message.getLastError()).contains("smtp down");
        assertThat(message.getAttemptCount()).isEqualTo(1);
    }

    @Test
    void marksFailedWhenAttemptsExhausted() {
        NotificationMessage message = message(NotificationMessageStatus.SENDING, 3, 3);
        NotificationSource source = source(true);
        stubMessageAndSource(message, source);
        doThrow(new RuntimeException("boom"))
                .when(channelService).send(eq(source), any(), eq(message));

        service.deliverClaimed(100);

        assertThat(message.getStatus()).isEqualTo(NotificationMessageStatus.FAILED);
        assertThat(message.getNextRetryAt()).isNull();
        assertThat(message.getFinishedAt()).isNotNull();
    }

    @Test
    void testMessagesNeverRetry() {
        NotificationMessage message = message(NotificationMessageStatus.SENDING, 1, 3);
        message.setIsTest(true);
        NotificationSource source = source(true);
        stubMessageAndSource(message, source);
        doThrow(new RuntimeException("boom"))
                .when(channelService).send(eq(source), any(), eq(message));

        service.deliverClaimed(100);

        assertThat(message.getStatus()).isEqualTo(NotificationMessageStatus.FAILED);
    }

    @Test
    void failsWhenSourceDisabledOrMissing() {
        NotificationMessage message = message(NotificationMessageStatus.SENDING, 1, 3);
        NotificationSource disabled = source(false);
        stubMessageAndSource(message, disabled);

        service.deliverClaimed(100);
        assertThat(message.getStatus()).isEqualTo(NotificationMessageStatus.FAILED);
        assertThat(message.getLastError()).contains("停用");

        NotificationMessage missing = message(NotificationMessageStatus.SENDING, 1, 3);
        when(messageRepository.findById(100)).thenReturn(Optional.of(missing));
        when(sourceRepository.findById(5)).thenReturn(Optional.empty());

        service.deliverClaimed(100);
        assertThat(missing.getStatus()).isEqualTo(NotificationMessageStatus.FAILED);
        assertThat(missing.getLastError()).contains("不存在");
    }

    @Test
    void ignoresMessageThatIsNotSending() {
        NotificationMessage message = message(NotificationMessageStatus.SUCCESS, 1, 3);
        when(messageRepository.findById(100)).thenReturn(Optional.of(message));

        service.deliverClaimed(100);

        verify(messageRepository, never()).save(any());
        verify(channelService, never()).send(any(), any(), any());
    }

    @Test
    void sendTestMarksSendingAndDelivers() {
        NotificationMessage message = message(NotificationMessageStatus.PENDING, 0, 1);
        NotificationSource source = source(true);
        stubMessageAndSource(message, source);

        service.sendTest(100);

        assertThat(message.getAttemptCount()).isEqualTo(1);
        assertThat(message.getStatus()).isEqualTo(NotificationMessageStatus.SUCCESS);
    }

    private NotificationMessage message(NotificationMessageStatus status, int attempts, int maxAttempts) {
        NotificationMessage message = new NotificationMessage()
                .setSourceId(5)
                .setSourceName("企业微信告警")
                .setChannelType(NotificationChannelType.WECOM)
                .setTitle("标题")
                .setContent("正文")
                .setSeverity(NotificationSeverity.INFO)
                .setStatus(status)
                .setAttemptCount(attempts)
                .setMaxAttempts(maxAttempts)
                .setIsTest(false)
                .setRequestVariables("{}");
        message.setId(100);
        return message;
    }

    private NotificationSource source(boolean enabled) {
        NotificationSource source = new NotificationSource()
                .setName("企业微信告警")
                .setType(NotificationChannelType.WECOM)
                .setEnabled(enabled);
        source.setId(5);
        return source;
    }

    private void stubMessageAndSource(NotificationMessage message, NotificationSource source) {
        when(messageRepository.findById(100)).thenReturn(Optional.of(message));
        when(sourceRepository.findById(5)).thenReturn(Optional.of(source));
        when(sourceService.readConfig(source)).thenReturn(Map.of(
                "webhook_url", "https://example.com/hook"));
    }
}
