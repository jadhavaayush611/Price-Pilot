package com.pricepilot.collection;

import com.pricepilot.product.ProductEntity;
import com.pricepilot.product.ProductRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CollectionConfigurationAndSchedulerTest {

    @Configuration
    @EnableConfigurationProperties(CollectionProperties.class)
    static class PropsConfig {
    }

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(PropsConfig.class, DeterministicMockFeedAdapter.class);

    @Test
    @DisplayName("15-17. Collection and mock are disabled by default; missing mock property does not register mock adapter")
    void defaultsAndMissingMockProperty() {
        contextRunner.run(ctx -> {
            CollectionProperties props = ctx.getBean(CollectionProperties.class);
            assertFalse(props.isEnabled(), "Collection must be disabled by default");
            assertFalse(props.isMockEnabled(), "Mock must be disabled by default");
            assertEquals(3_600_000L, props.getIntervalMs());
            assertThat(ctx).doesNotHaveBean(DeterministicMockFeedAdapter.class);
        });
    }

    @Test
    @DisplayName("18-19. Production profile never registers mock adapter even when mock-enabled=true")
    void productionProfileExcludesMockAdapterEvenWhenEnvEnabled() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=prod",
                        "pricepilot.collection.mock-enabled=true"
                )
                .run(ctx -> {
                    assertThat(ctx).doesNotHaveBean(DeterministicMockFeedAdapter.class);
                });
    }

    @Test
    @DisplayName("Non-prod profile registers mock adapter only when mock-enabled=true")
    void nonProdRegistersMockWhenExplicitlyEnabled() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "pricepilot.collection.mock-enabled=true"
                )
                .run(ctx -> {
                    assertThat(ctx).hasSingleBean(DeterministicMockFeedAdapter.class);
                    assertTrue(ctx.getBean(DeterministicMockFeedAdapter.class).isAuthorizedAndHealthy());
                });
    }

    @Test
    @DisplayName("20. Dedicated scheduler does not enable global @EnableScheduling / PriceAlertScheduler")
    void dedicatedSchedulerDoesNotActivateGlobalScheduling() {
        new ApplicationContextRunner()
                .withUserConfiguration(PropsConfig.class, CollectionSchedulingConfiguration.class)
                .withBean(ScheduledPriceCollectionRunner.class, () -> mock(ScheduledPriceCollectionRunner.class))
                .withPropertyValues("pricepilot.collection.enabled=true", "pricepilot.collection.interval-ms=5000")
                .run(ctx -> {
                    assertThat(ctx).doesNotHaveBean(ScheduledAnnotationBeanPostProcessor.class);
                    CollectionSchedulingConfiguration scheduling = ctx.getBean(CollectionSchedulingConfiguration.class);
                    assertTrue(scheduling.isRunning());
                    assertTrue(scheduling.isTaskScheduled());
                });
    }

    @Test
    @DisplayName("21, 24. Collection disabled does not schedule task; enabled scheduler shuts down cleanly")
    void disabledDoesNotScheduleAndShutdownIsGraceful() {
        CollectionProperties disabledProps = new CollectionProperties();
        disabledProps.setEnabled(false);
        ScheduledPriceCollectionRunner mockRunner = mock(ScheduledPriceCollectionRunner.class);

        CollectionSchedulingConfiguration disabledConfig =
                new CollectionSchedulingConfiguration(disabledProps, mockRunner);
        disabledConfig.start();
        assertTrue(disabledConfig.isRunning());
        assertFalse(disabledConfig.isTaskScheduled());
        disabledConfig.stop();
        assertFalse(disabledConfig.isRunning());

        // Enabled lifecycle start + graceful stop
        CollectionProperties enabledProps = new CollectionProperties();
        enabledProps.setEnabled(true);
        enabledProps.setIntervalMs(60_000L);
        CollectionSchedulingConfiguration enabledConfig =
                new CollectionSchedulingConfiguration(enabledProps, mockRunner);
        enabledConfig.start();
        assertTrue(enabledConfig.isTaskScheduled());
        enabledConfig.stop();
        assertFalse(enabledConfig.isTaskScheduled());
        assertFalse(enabledConfig.isRunning());
    }

    @Test
    @DisplayName("22. Fixed-delay interval validation rejects invalid bounds and honors valid config")
    void fixedDelayValidationAndDisabledRunnerSkip() {
        CollectionProperties badProps = new CollectionProperties();
        badProps.setIntervalMs(500L);
        assertThrows(IllegalArgumentException.class, badProps::validate);

        CollectionProperties disabledProps = new CollectionProperties();
        disabledProps.setEnabled(false);
        ScheduledPriceCollectionRunner runner = new ScheduledPriceCollectionRunner(
                disabledProps,
                List.of(),
                mock(ProductRepository.class),
                mock(ObservationNormalizationService.class),
                mock(PriceObservationIngestionService.class)
        );
        CollectionRunResult res = runner.runCollectionCycle();
        assertTrue(res.skippedBecauseDisabledOrRunning());
    }

    @Test
    @DisplayName("23. Concurrent collection runs do not overlap due to re-entrancy guard")
    void noOverlappingCollectionRuns() throws Exception {
        CollectionProperties props = new CollectionProperties();
        props.setEnabled(true);

        ProductRepository productRepo = mock(ProductRepository.class);
        ProductEntity prod = new ProductEntity();
        prod.setId(UUID.randomUUID());
        when(productRepo.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(prod)));

        CountDownLatch enteredAdapter = new CountDownLatch(1);
        CountDownLatch releaseAdapter = new CountDownLatch(1);

        PriceCollectionAdapter slowAdapter = new PriceCollectionAdapter() {
            @Override
            public String getProviderId() {
                return "slow-test-adapter";
            }

            @Override
            public boolean isAuthorizedAndHealthy() {
                return true;
            }

            @Override
            public List<CollectedPriceObservation> fetchLatestObservations(CollectionQueryContext context) {
                enteredAdapter.countDown();
                try {
                    releaseAdapter.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return List.of();
            }
        };

        ScheduledPriceCollectionRunner runner = new ScheduledPriceCollectionRunner(
                props,
                List.of(slowAdapter),
                productRepo,
                mock(ObservationNormalizationService.class),
                mock(PriceObservationIngestionService.class)
        );

        Thread t1 = new Thread(runner::runCollectionCycle);
        t1.start();
        assertTrue(enteredAdapter.await(3, TimeUnit.SECONDS));
        assertTrue(runner.isRunning());

        // Second concurrent invocation must skip immediately
        CollectionRunResult concurrentRes = runner.runCollectionCycle();
        assertTrue(concurrentRes.skippedBecauseDisabledOrRunning());

        releaseAdapter.countDown();
        t1.join(3000);
        assertFalse(runner.isRunning());
    }

    @Test
    @DisplayName("Runner isolates malformed observation without aborting valid batch items")
    void runnerIsolatesInvalidObservationsFromValidBatch() {
        CollectionProperties props = new CollectionProperties();
        props.setEnabled(true);

        UUID prodId = UUID.randomUUID();
        ProductEntity prod = new ProductEntity();
        prod.setId(prodId);
        ProductRepository productRepo = mock(ProductRepository.class);
        when(productRepo.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(prod)));

        CollectedPriceObservation bad = new CollectedPriceObservation(
                prodId, null, "test", "s1", new BigDecimal("-5.00"), "USD", Instant.now().minusSeconds(60), "LIVE", "VERIFIED");
        CollectedPriceObservation good = new CollectedPriceObservation(
                prodId, null, "test", "s2", new BigDecimal("50.00"), "USD", Instant.now().minusSeconds(60), "LIVE", "VERIFIED");

        PriceCollectionAdapter adapter = new PriceCollectionAdapter() {
            @Override public String getProviderId() { return "test"; }
            @Override public boolean isAuthorizedAndHealthy() { return true; }
            @Override public List<CollectedPriceObservation> fetchLatestObservations(CollectionQueryContext context) {
                return List.of(bad, good);
            }
        };

        ObservationNormalizationService norm = mock(ObservationNormalizationService.class);
        when(norm.normalizeAndValidate(bad, false)).thenThrow(new ObservationValidationException("negative"));
        NormalizedPriceObservation normalizedGood = new NormalizedPriceObservation(
                UUID.randomUUID(), prodId, null, "test", "s2",
                new BigDecimal("50.00"), "USD", new BigDecimal("50.00"), "USD",
                BigDecimal.ONE, "IDENTITY", Instant.now(), Instant.now().minusSeconds(60),
                "LIVE", "VERIFIED", "a".repeat(64), Instant.now()
        );
        when(norm.normalizeAndValidate(good, false)).thenReturn(normalizedGood);

        PriceObservationIngestionService ingestion = mock(PriceObservationIngestionService.class);
        when(ingestion.persistIdempotently(normalizedGood)).thenReturn(true);

        ScheduledPriceCollectionRunner runner = new ScheduledPriceCollectionRunner(
                props, List.of(adapter), productRepo, norm, ingestion);

        CollectionRunResult res = runner.runCollectionCycle();
        assertEquals(1, res.accepted());
        assertEquals(0, res.deduplicated());
        assertEquals(1, res.rejected());
        assertEquals(0, res.adapterFailures());
    }
}
