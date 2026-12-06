package com.coolxer.plugin.node.manager.service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class RetentionScheduler {

    private static final Logger LOG = LoggerFactory.getLogger(RetentionScheduler.class);

    private final UploadService uploads;
    private final ShellService shells;
    private final ScheduledExecutorService scheduler;

    public RetentionScheduler(UploadService uploads, ShellService shells) {
        this.uploads = uploads;
        this.shells = shells;
        AtomicInteger counter = new AtomicInteger();
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "znm-retention-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    @PostConstruct
    public void start() {
        scheduler.scheduleWithFixedDelay(this::runOnce, 1, 24, TimeUnit.HOURS);
    }

    @PreDestroy
    public void stop() {
        scheduler.shutdownNow();
    }

    private void runOnce() {
        try {
            int uploadRows = uploads.cleanupUnattached(24);
            shells.cleanup();
            LOG.info("节点管理器清理完成 unattached_files={}", uploadRows);
        } catch (Exception exception) {
            LOG.warn("节点管理器保留策略清理失败: {}", exception.getMessage());
        }
    }
}
