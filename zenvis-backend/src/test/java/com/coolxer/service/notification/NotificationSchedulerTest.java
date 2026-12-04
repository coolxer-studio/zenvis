package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationMessageStatus;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.repository.NotificationMessageRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.atLeastOnce;

class NotificationSchedulerTest {

    private NotificationMessageRepository messageRepository;
    private NotificationDispatchService dispatchService;
    private NotificationScheduler scheduler;

    @BeforeEach
    void setUp() {
        messageRepository = mock(NotificationMessageRepository.class);
        dispatchService = mock(NotificationDispatchService.class);
        scheduler = new NotificationScheduler(messageRepository, dispatchService, 2, 300);
        scheduler.initialize();
    }

    @AfterEach
    void tearDown() {
        scheduler.shutdown();
    }

    @Test
    void dispatchesClaimedMessage() {
        NotificationMessage message = message(1);
        when(messageRepository.findNextRunnable(any(), any(), any()))
                .thenReturn(List.of(message));
        when(messageRepository.claim(eq(1), eq(NotificationMessageStatus.SENDING), any(), any()))
                .thenReturn(1);

        scheduler.dispatch();

        verify(dispatchService, timeout(2000).atLeastOnce()).deliverClaimed(1);
    }

    @Test
    void skipsWhenNoRunnableMessage() {
        when(messageRepository.findNextRunnable(any(), any(), any())).thenReturn(List.of());

        scheduler.dispatch();

        verify(dispatchService, never()).deliverClaimed(anyInt());
    }

    @Test
    void skipsWhenCasClaimLoses() {
        NotificationMessage message = message(1);
        when(messageRepository.findNextRunnable(any(), any(), any()))
                .thenReturn(List.of(message));
        when(messageRepository.claim(eq(1), eq(NotificationMessageStatus.SENDING), any(), any()))
                .thenReturn(0);

        scheduler.dispatch();

        verify(dispatchService, never()).deliverClaimed(anyInt());
    }

    @Test
    void recoversStaleSendingMessages() {
        when(messageRepository.recoverStaleSending(any(), any(), any(), any(), any()))
                .thenReturn(2);

        scheduler.recoverInterruptedMessages();

        verify(messageRepository).recoverStaleSending(
                eq(NotificationMessageStatus.SENDING),
                eq(NotificationMessageStatus.RETRY_WAIT),
                any(Date.class),
                any(Date.class),
                eq("发送任务中断，已重新排队"));
    }

    private NotificationMessage message(int id) {
        NotificationMessage message = new NotificationMessage();
        message.setId(id);
        return message;
    }
}
