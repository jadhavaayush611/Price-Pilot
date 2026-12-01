package com.pricepilot.collection;

import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ScheduledFuture;

/**
 * Dedicated lifecycle-managed scheduler for {@link ScheduledPriceCollectionRunner}.
 * Deliberately avoids global {@code @EnableScheduling} so unrelated scheduled beans
 * (such as {@code PriceAlertScheduler}) are not activated as a side effect.
 */
@Configuration
public class CollectionSchedulingConfiguration implements SmartLifecycle {

    private final CollectionProperties properties;
    private final ScheduledPriceCollectionRunner runner;

    private ThreadPoolTaskScheduler taskScheduler;
    private ScheduledFuture<?> scheduledTask;
    private volatile boolean lifecycleRunning = false;

    public CollectionSchedulingConfiguration(
            CollectionProperties properties,
            ScheduledPriceCollectionRunner runner) {
        this.properties = properties;
        this.runner = runner;
    }

    @Override
    public synchronized void start() {
        if (lifecycleRunning) {
            return;
        }
        if (!properties.isEnabled()) {
            lifecycleRunning = true;
            return;
        }

        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("price-collection-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(10);
        scheduler.initialize();

        this.taskScheduler = scheduler;
        Duration interval = Duration.ofMillis(properties.getIntervalMs());
        this.scheduledTask = scheduler.scheduleWithFixedDelay(
                runner::runCollectionCycle,
                Instant.now().plus(interval),
                interval
        );
        this.lifecycleRunning = true;
    }

    @Override
    public synchronized void stop() {
        if (scheduledTask != null) {
            scheduledTask.cancel(false);
            scheduledTask = null;
        }
        if (taskScheduler != null) {
            taskScheduler.shutdown();
            taskScheduler = null;
        }
        lifecycleRunning = false;
    }

    @Override
    public boolean isRunning() {
        return lifecycleRunning;
    }

    public boolean isTaskScheduled() {
        return scheduledTask != null && !scheduledTask.isCancelled();
    }
}
