package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.model.ApiModels.NodeView;
import com.coolxer.plugin.node.manager.repository.ClickHouseMetricsRepository;
import com.coolxer.plugin.node.manager.repository.NodeRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class PollingScheduler {

    private static final Logger LOG = LoggerFactory.getLogger(PollingScheduler.class);

    private final NodeRepository nodes;
    private final NodeService nodeService;
    private final SettingsService settings;
    private final ClickHouseMetricsRepository metrics;
    private final ScheduledExecutorService scheduler;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile ExecutorService workers;

    public PollingScheduler(NodeRepository nodes, NodeService nodeService, SettingsService settings,
                            ClickHouseMetricsRepository metrics) {
        this.nodes = nodes;
        this.nodeService = nodeService;
        this.settings = settings;
        this.metrics = metrics;
        AtomicInteger counter = new AtomicInteger();
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "znm-poller-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    @PostConstruct
    public void start() {
        scheduler.scheduleWithFixedDelay(this::tick, 5, settings.pollInterval(), TimeUnit.SECONDS);
    }

    @PreDestroy
    public void stop() {
        scheduler.shutdownNow();
        ExecutorService current = workers;
        if (current != null) {
            current.shutdownNow();
        }
    }

    private void tick() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            metrics.flush();
            List<NodeView> enabled = nodes.allEnabled();
            if (enabled.isEmpty()) {
                return;
            }
            int concurrency = Math.max(1, Math.min(128, settings.pollConcurrency()));
            ExecutorService pool = Executors.newFixedThreadPool(concurrency, runnable -> {
                Thread thread = new Thread(runnable, "znm-poll-worker");
                thread.setDaemon(true);
                return thread;
            });
            workers = pool;
            List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
            for (NodeView node : enabled) {
                futures.add(pool.submit(() -> nodeService.poll(node)));
            }
            for (java.util.concurrent.Future<?> future : futures) {
                try {
                    future.get(60, TimeUnit.SECONDS);
                } catch (Exception exception) {
                    LOG.debug("节点轮询任务未正常结束: {}", exception.getMessage());
                }
            }
            pool.shutdown();
        } catch (Exception exception) {
            LOG.warn("节点轮询周期失败: {}", exception.getMessage());
        } finally {
            running.set(false);
        }
    }
}
