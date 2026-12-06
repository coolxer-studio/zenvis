package com.coolxer.plugin.node.manager.service;

import com.coolxer.plugin.node.manager.repository.TaskRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class TaskScheduler {

    private static final Logger LOG = LoggerFactory.getLogger(TaskScheduler.class);

    private final TaskRepository repository;
    private final TaskService tasks;
    private final ScheduledExecutorService scheduler;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public TaskScheduler(TaskRepository repository, TaskService tasks) {
        this.repository = repository;
        this.tasks = tasks;
        AtomicInteger counter = new AtomicInteger();
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "znm-cron-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    @PostConstruct
    public void start() {
        scheduler.scheduleWithFixedDelay(this::tick, 2, 1, TimeUnit.SECONDS);
    }

    @PreDestroy
    public void stop() {
        scheduler.shutdownNow();
    }

    private void tick() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            List<TaskRepository.ScheduleTask> due = repository.dueSchedules(Instant.now());
            for (TaskRepository.ScheduleTask definition : due) {
                try {
                    if ("ONCE".equals(definition.scheduleMode())) {
                        repository.markOnceScheduleRan(definition.id());
                    } else {
                        Instant next = tasks.nextRun(definition.cronExpr());
                        repository.markScheduleRan(definition.id(), next);
                    }
                    tasks.runFromSchedule(definition, AuthService.Operator.system());
                } catch (Exception exception) {
                    repository.markLastRunStatus(definition.id(), "FAILED");
                    LOG.warn("周期任务触发失败 task={}: {}", definition.id(), exception.getMessage());
                    if ("CRON".equals(definition.scheduleMode())) {
                        tasks.scheduleNext(definition.id(), definition.cronExpr());
                    }
                }
            }
        } catch (Exception exception) {
            LOG.warn("周期任务扫描失败: {}", exception.getMessage());
        } finally {
            running.set(false);
        }
    }
}
