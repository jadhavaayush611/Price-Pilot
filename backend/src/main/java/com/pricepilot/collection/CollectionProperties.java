package com.pricepilot.collection;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Typed configuration for the WU-03 automated price collection pipeline.
 * Fail-safe defaults ensure collection and mock feed are disabled unless explicitly enabled.
 */
@Configuration
@ConfigurationProperties(prefix = "pricepilot.collection")
@Getter
@Setter
public class CollectionProperties {

    public static final long MIN_INTERVAL_MS = 1_000L;
    public static final long MAX_INTERVAL_MS = 7L * 24L * 60L * 60L * 1000L;
    public static final int MAX_PRODUCTS_PER_RUN_LIMIT = 500;
    public static final int MAX_MOCK_DAYS_LIMIT = 30;

    /**
     * Master enablement flag for scheduled price collection. Fail-safe default: false.
     */
    private boolean enabled = false;

    /**
     * Enables the offline deterministic mock feed adapter outside production. Fail-safe default: false.
     */
    private boolean mockEnabled = false;

    /**
     * Fixed delay between collection runs in milliseconds. Default: 3600000 (1 hour).
     */
    private long intervalMs = 3_600_000L;

    /**
     * Maximum number of products to include in a single scheduled collection run.
     */
    private int maxProductsPerRun = 50;

    /**
     * Number of deterministic daily observations generated per product by the mock adapter.
     */
    private int mockDaysPerProduct = 7;

    @PostConstruct
    public void validate() {
        if (intervalMs < MIN_INTERVAL_MS || intervalMs > MAX_INTERVAL_MS) {
            throw new IllegalArgumentException(
                    "pricepilot.collection.interval-ms must be between " + MIN_INTERVAL_MS
                            + " and " + MAX_INTERVAL_MS + " ms, but was: " + intervalMs);
        }
        if (maxProductsPerRun < 1 || maxProductsPerRun > MAX_PRODUCTS_PER_RUN_LIMIT) {
            throw new IllegalArgumentException(
                    "pricepilot.collection.max-products-per-run must be between 1 and "
                            + MAX_PRODUCTS_PER_RUN_LIMIT + ", but was: " + maxProductsPerRun);
        }
        if (mockDaysPerProduct < 1 || mockDaysPerProduct > MAX_MOCK_DAYS_LIMIT) {
            throw new IllegalArgumentException(
                    "pricepilot.collection.mock-days-per-product must be between 1 and "
                            + MAX_MOCK_DAYS_LIMIT + ", but was: " + mockDaysPerProduct);
        }
    }
}
