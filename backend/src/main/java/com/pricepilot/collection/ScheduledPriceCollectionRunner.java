package com.pricepilot.collection;

import com.pricepilot.product.ProductEntity;
import com.pricepilot.product.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Orchestrates bounded price observation collection across authorized, healthy
 * {@link PriceCollectionAdapter} beans without global {@code @EnableScheduling}.
 */
@Component
public class ScheduledPriceCollectionRunner {

    private static final Logger log = LoggerFactory.getLogger(ScheduledPriceCollectionRunner.class);

    private final CollectionProperties properties;
    private final List<PriceCollectionAdapter> adapters;
    private final ProductRepository productRepository;
    private final ObservationNormalizationService normalizationService;
    private final PriceObservationIngestionService ingestionService;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean(false);

    @org.springframework.beans.factory.annotation.Autowired
    public ScheduledPriceCollectionRunner(
            CollectionProperties properties,
            List<PriceCollectionAdapter> adapters,
            ProductRepository productRepository,
            ObservationNormalizationService normalizationService,
            PriceObservationIngestionService ingestionService) {
        this(properties, adapters, productRepository, normalizationService, ingestionService, Clock.systemUTC());
    }

    public ScheduledPriceCollectionRunner(
            CollectionProperties properties,
            List<PriceCollectionAdapter> adapters,
            ProductRepository productRepository,
            ObservationNormalizationService normalizationService,
            PriceObservationIngestionService ingestionService,
            Clock clock) {
        this.properties = properties;
        this.adapters = adapters != null ? adapters : List.of();
        this.productRepository = productRepository;
        this.normalizationService = normalizationService;
        this.ingestionService = ingestionService;
        this.clock = clock;
    }

    public CollectionRunResult runCollectionCycle() {
        if (!properties.isEnabled()) {
            return new CollectionRunResult(0, 0, 0, 0, true);
        }
        if (!running.compareAndSet(false, true)) {
            log.warn("Skipping price collection cycle because a previous run is still active.");
            return new CollectionRunResult(0, 0, 0, 0, true);
        }

        try {
            List<UUID> productIds = productRepository
                    .findAll(PageRequest.of(0, properties.getMaxProductsPerRun()))
                    .stream()
                    .map(ProductEntity::getId)
                    .toList();

            if (productIds.isEmpty()) {
                log.info("Price collection cycle skipped: no products found.");
                return new CollectionRunResult(0, 0, 0, 0, false);
            }

            Instant referenceTime = clock.instant().truncatedTo(ChronoUnit.SECONDS);
            CollectionQueryContext context = new CollectionQueryContext(
                    productIds,
                    List.of(),
                    referenceTime,
                    properties.getMockDaysPerProduct()
            );

            int accepted = 0;
            int deduplicated = 0;
            int rejected = 0;
            int adapterFailures = 0;

            for (PriceCollectionAdapter adapter : adapters) {
                if (!adapter.isAuthorizedAndHealthy()) {
                    log.debug("Skipping unauthorized or unhealthy adapter: {}", adapter.getProviderId());
                    continue;
                }

                List<CollectedPriceObservation> rawObservations;
                try {
                    rawObservations = adapter.fetchLatestObservations(context);
                } catch (Exception ex) {
                    adapterFailures++;
                    log.error("Adapter '{}' failed during fetch: {}", adapter.getProviderId(), ex.getMessage());
                    continue;
                }

                if (rawObservations == null || rawObservations.isEmpty()) {
                    continue;
                }

                boolean isMock = adapter instanceof DeterministicMockFeedAdapter
                        || DeterministicMockFeedAdapter.PROVIDER_ID.equalsIgnoreCase(adapter.getProviderId());

                for (CollectedPriceObservation raw : rawObservations) {
                    NormalizedPriceObservation normalized;
                    try {
                        normalized = normalizationService.normalizeAndValidate(raw, isMock);
                    } catch (ObservationValidationException ex) {
                        rejected++;
                        log.warn("Rejected invalid observation from provider '{}': {}",
                                adapter.getProviderId(), ex.getMessage());
                        continue;
                    }

                    boolean inserted = ingestionService.persistIdempotently(normalized);
                    if (inserted) {
                        accepted++;
                    } else {
                        deduplicated++;
                    }
                }
            }

            log.info("Price collection cycle complete: accepted={}, deduplicated={}, rejected={}, adapterFailures={}",
                    accepted, deduplicated, rejected, adapterFailures);
            return new CollectionRunResult(accepted, deduplicated, rejected, adapterFailures, false);
        } finally {
            running.set(false);
        }
    }

    public boolean isRunning() {
        return running.get();
    }
}
