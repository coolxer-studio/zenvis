package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationMessageStatus;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.repository.NotificationMessageRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 通知消息异步调度器。
 */
@Slf4j
@Component
public class NotificationScheduler {

    private static final List<NotificationMessageStatus> CLAIMABLE = List.of(
            NotificationMessageStatus.PENDING,
            NotificationMessageStatus.RETRY_WAIT);

    private final NotificationMessageRepository messageRepository;
    private final NotificationDispatchService dispatchService;
    private final int maxConcurrency;
    private final long staleSeconds;
    private final AtomicInteger workerSequence = new AtomicInteger();
    private final Semaphore slots;
    private ExecutorService workers;

    public NotificationScheduler(NotificationMessageRepository messageRepository,
                                 NotificationDispatchService dispatchService,
                                 @Value("${app.notification.max-concurrency:4}") int maxConcurrency,
                                 @Value("${app.notification.sending-stale-seconds:300}") long staleSeconds) {
        this.messageRepository = messageRepository;
        this.dispatchService = dispatchService;
        this.maxConcurrency = Math.max(maxConcurrency, 1);
        this.staleSeconds = Math.max(staleSeconds, 30);
        this.slots = new Semaphore(this.maxConcurrency);
    }

    @PostConstruct
    public void initialize() {
        workers = Executors.newFixedThreadPool(maxConcurrency, runnable -> {
            Thread thread = new Thread(runnable,
                    "notification-worker-" + workerSequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterruptedMessages() {
        try {
            Date now = new Date();
            Date staleBefore = new Date(now.getTime() - staleSeconds * 1000L);
            int recovered = messageRepository.recoverStaleSending(
                    NotificationMessageStatus.SENDING,
                    NotificationMessageStatus.RETRY_WAIT,
                    staleBefore,
                    now,
                    "发送任务中断，已重新排队");
            if (recovered > 0) {
                log.warn("已重新入队 {} 条中断的通知消息", recovered);
            }
        } catch (RuntimeException e) {
            log.error("恢复中断通知消息失败", e);
        }
    }

    @Scheduled(fixedDelayString = "${app.notification.dispatch-delay-ms:2000}")
    public void dispatch() {
        try {
            while (slots.tryAcquire()) {
                boolean submitted;
                try {
                    submitted = claimAndSubmit();
                } catch (RuntimeException e) {
                    slots.release();
                    throw e;
                }
                if (!submitted) {
                    slots.release();
                    break;
                }
            }
        } catch (RuntimeException e) {
            log.error("通知消息调度失败", e);
        }
    }

    private boolean claimAndSubmit() {
        Date now = new Date();
        Optional<NotificationMessage> candidate = messageRepository.findNextRunnable(
                CLAIMABLE, now, PageRequest.of(0, 1)).stream().findFirst();
        if (candidate.isEmpty()) {
            return false;
        }
        NotificationMessage message = candidate.get();
        int claimed = messageRepository.claim(message.getId(),
                NotificationMessageStatus.SENDING,
                CLAIMABLE,
                now);
        if (claimed != 1) {
            return false;
        }
        try {
            workers.submit(() -> {
                try {
                    dispatchService.deliverClaimed(message.getId());
                } finally {
                    slots.release();
                }
            });
        } catch (RuntimeException e) {
            slots.release();
            throw e;
        }
        return true;
    }

    @PreDestroy
    public void shutdown() {
        if (workers != null) {
            workers.shutdownNow();
            try {
                workers.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
