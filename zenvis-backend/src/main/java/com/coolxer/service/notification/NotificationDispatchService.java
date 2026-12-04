package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationMessageStatus;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.entity.NotificationSource;
import com.coolxer.dao.mysql.repository.NotificationMessageRepository;
import com.coolxer.dao.mysql.repository.NotificationSourceRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 通知消息的实际投递和状态推进。
 */
@Slf4j
@Service
public class NotificationDispatchService {

    private final NotificationMessageRepository messageRepository;
    private final NotificationSourceRepository sourceRepository;
    private final NotificationSourceService sourceService;
    private final NotificationChannelService channelService;
    private final NotificationChannelConfig channelConfig;
    private final NotificationErrorSanitizer errorSanitizer;
    private final int[] retryDelays;

    public NotificationDispatchService(NotificationMessageRepository messageRepository,
                                       NotificationSourceRepository sourceRepository,
                                       NotificationSourceService sourceService,
                                       NotificationChannelService channelService,
                                       NotificationChannelConfig channelConfig,
                                       NotificationErrorSanitizer errorSanitizer,
                                       @Value("${app.notification.retry-delays-seconds:30,120,600}") String retryDelays) {
        this.messageRepository = messageRepository;
        this.sourceRepository = sourceRepository;
        this.sourceService = sourceService;
        this.channelService = channelService;
        this.channelConfig = channelConfig;
        this.errorSanitizer = errorSanitizer;
        this.retryDelays = Arrays.stream(retryDelays.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .mapToInt(Integer::parseInt)
                .toArray();
    }

    @Transactional
    public void sendTest(Integer messageId) {
        NotificationMessage message = messageRepository.findById(messageId).orElse(null);
        if (message == null) {
            return;
        }
        message.setStatus(NotificationMessageStatus.SENDING)
                .setAttemptCount(1)
                .setLastAttemptAt(new Date());
        messageRepository.save(message);
        deliver(message);
    }

    @Transactional
    public void deliverClaimed(Integer messageId) {
        NotificationMessage message = messageRepository.findById(messageId).orElse(null);
        if (message == null || message.getStatus() != NotificationMessageStatus.SENDING) {
            return;
        }
        deliver(message);
    }

    private void deliver(NotificationMessage message) {
        NotificationSource source = message.getSourceId() == null
                ? null : sourceRepository.findById(message.getSourceId()).orElse(null);
        if (source == null) {
            markFailed(message, "通知源不存在", List.of());
            return;
        }
        if (!Boolean.TRUE.equals(source.getEnabled())) {
            markFailed(message, "通知源已停用", List.of());
            return;
        }
        Map<String, Object> config;
        try {
            config = sourceService.readConfig(source);
            channelService.validate(source.getType(), config);
            channelService.send(source, config, message);
            markSuccess(message);
        } catch (Exception e) {
            List<String> secrets = List.of();
            try {
                config = sourceService.readConfig(source);
                secrets = channelConfig.sensitiveValues(source.getType(), config);
            } catch (Exception ignored) {
                // 配置不可读时只记录脱敏后的通用错误。
            }
            markFailure(message, errorSanitizer.sanitize(e, secrets));
            log.warn("通知消息发送失败, messageId={}, sourceId={}", message.getId(), message.getSourceId());
        }
    }

    private void markSuccess(NotificationMessage message) {
        message.setStatus(NotificationMessageStatus.SUCCESS)
                .setLastError(null)
                .setNextRetryAt(null)
                .setSentAt(new Date())
                .setFinishedAt(new Date());
        messageRepository.save(message);
    }

    private void markFailure(NotificationMessage message, String error) {
        int attempts = message.getAttemptCount() == null ? 0 : message.getAttemptCount();
        int maxAttempts = message.getMaxAttempts() == null
                ? 3 : message.getMaxAttempts();
        message.setLastError(error);
        if (attempts < maxAttempts && !Boolean.TRUE.equals(message.getIsTest())) {
            message.setStatus(NotificationMessageStatus.RETRY_WAIT)
                    .setNextRetryAt(nextRetryAt(attempts));
        } else {
            markFailed(message, error, List.of());
        }
        messageRepository.save(message);
    }

    private void markFailed(NotificationMessage message, String error, List<String> secrets) {
        String sanitized = errorSanitizer.sanitize(new RuntimeException(error), secrets);
        message.setStatus(NotificationMessageStatus.FAILED)
                .setLastError(sanitized)
                .setNextRetryAt(null)
                .setFinishedAt(new Date());
        messageRepository.save(message);
    }

    private Date nextRetryAt(int attempts) {
        int seconds = retryDelays.length == 0
                ? 30 : retryDelays[Math.min(Math.max(attempts - 1, 0), retryDelays.length - 1)];
        return new Date(System.currentTimeMillis() + seconds * 1000L);
    }
}
