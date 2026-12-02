package com.pricepilot.intelligence.alert.predictive;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Isolated scheduling configuration for WU-08 predictive outbox worker and recovery sweeper.
 * Disabled by default so existing {@code @Scheduled} beans do not activate unexpectedly.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(
        name = "pricepilot.alerts.predictive.scheduling-enabled",
        havingValue = "true",
        matchIfMissing = false
)
public class PredictiveAlertSchedulingConfig {

    private final PredictiveOutboxWorker worker;
    private final PredictiveOutboxRecoverySweeper sweeper;

    public PredictiveAlertSchedulingConfig(
            PredictiveOutboxWorker worker,
            PredictiveOutboxRecoverySweeper sweeper) {
        this.worker = worker;
        this.sweeper = sweeper;
    }

    @Scheduled(fixedDelayString = "${pricepilot.alerts.predictive.worker-delay-ms:5000}")
    public void runWorkerTick() {
        worker.processNextDue();
    }

    @Scheduled(fixedDelayString = "${pricepilot.alerts.predictive.sweeper-delay-ms:60000}")
    public void runSweeperTick() {
        sweeper.sweepExpiredLeases();
    }
}
