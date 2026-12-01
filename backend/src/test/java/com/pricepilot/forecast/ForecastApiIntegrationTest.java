package com.pricepilot.forecast;

import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import com.pricepilot.product.ProductEntity;
import com.pricepilot.product.ProductRepository;
import com.pricepilot.seller.SellerEntity;
import com.pricepilot.seller.SellerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ForecastApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private SellerRepository sellerRepository;

    @Autowired
    private PriceObservationRepository observationRepository;

    private ProductEntity product;
    private ProductEntity emptyProduct;
    private SellerEntity sellerA;
    private SellerEntity sellerB;

    @BeforeEach
    void setUp() {
        product = productRepository.saveAndFlush(ProductEntity.builder()
                .name("WU-04 Forecast Product")
                .brand("TestBrand")
                .category("Electronics")
                .archived(false)
                .build());

        emptyProduct = productRepository.saveAndFlush(ProductEntity.builder()
                .name("WU-04 Empty Product")
                .brand("TestBrand")
                .category("Electronics")
                .archived(false)
                .build());

        sellerA = sellerRepository.saveAndFlush(SellerEntity.builder()
                .name("Seller A")
                .build());

        sellerB = sellerRepository.saveAndFlush(SellerEntity.builder()
                .name("Seller B")
                .build());

        Instant base = Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(10, ChronoUnit.DAYS);

        // Eligible genuine verified observations for Seller A (N=3)
        saveObs(product, sellerA, "100.00", base.plus(1, ChronoUnit.DAYS), "LIVE", "VERIFIED");
        saveObs(product, sellerA, "100.00", base.plus(2, ChronoUnit.DAYS), "OFFLINE_SNAPSHOT", "VERIFIED");
        saveObs(product, sellerA, "120.00", base.plus(3, ChronoUnit.DAYS), "LIVE", "VERIFIED");

        // Eligible genuine verified observation for Seller B (N=1 -> product-wide N=4)
        saveObs(product, sellerB, "140.00", base.plus(4, ChronoUnit.DAYS), "LIVE", "VERIFIED");

        // Ineligible SIMULATED / UNVERIFIED and LIVE / UNVERIFIED observations (must contribute 0)
        saveObs(product, sellerA, "999.00", base.plus(5, ChronoUnit.DAYS), "SIMULATED", "UNVERIFIED");
        saveObs(product, sellerA, "888.00", base.plus(6, ChronoUnit.DAYS), "LIVE", "UNVERIFIED");
    }

    @Test
    @DisplayName("21-27. ADR-17 repository isolation excludes SIMULATED & UNVERIFIED and isolates sellers")
    void adr17RepositoryIsolationAndCounts() {
        assertEquals(4L, observationRepository.countEligibleObservationsForProduct(product.getId()));

        List<PriceObservationEntity> productWide =
                observationRepository.findEligibleObservationsForProduct(product.getId());
        assertEquals(4, productWide.size());
        assertTrue(productWide.stream().noneMatch(o -> "SIMULATED".equals(o.getProvenanceType())));
        assertTrue(productWide.stream().allMatch(o -> "VERIFIED".equals(o.getVerificationStatus())));

        List<PriceObservationEntity> sellerAOnly =
                observationRepository.findEligibleObservationsForProductAndSeller(product.getId(), sellerA.getId());
        assertEquals(3, sellerAOnly.size());
        assertTrue(sellerAOnly.stream().allMatch(o -> sellerA.getId().equals(o.getSeller().getId())));

        List<PriceObservationEntity> sellerBOnly =
                observationRepository.findEligibleObservationsForProductAndSeller(product.getId(), sellerB.getId());
        assertEquals(1, sellerBOnly.size());
        assertTrue(sellerBOnly.stream().allMatch(o -> sellerB.getId().equals(o.getSeller().getId())));
    }

    @Test
    @DisplayName("28. Unauthenticated forecast request returns 401")
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/intelligence/forecasts/{id}", product.getId()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("29, 34. Authenticated forecast request returns 200 with TREND_ESTIMATE, enums, UTC timestamp, and null predictive fields")
    void authenticatedForecastReturnsTrendEstimate() throws Exception {
        // Seller A: baseline=[100,100]=100, recent=[120] -> +20.00%
        mockMvc.perform(get("/api/v1/intelligence/forecasts/{id}", product.getId())
                        .param("sellerId", sellerA.getId().toString())
                        .param("horizonDays", "14")
                        .with(user("testuser").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(product.getId().toString()))
                .andExpect(jsonPath("$.sellerId").value(sellerA.getId().toString()))
                .andExpect(jsonPath("$.horizonDays").value(14))
                .andExpect(jsonPath("$.eligibleObservationCount").value(3))
                .andExpect(jsonPath("$.status").value("TREND_ESTIMATE"))
                .andExpect(jsonPath("$.method").value("WINDOWED_BASELINE_PERCENTAGE"))
                .andExpect(jsonPath("$.percentageChange").value(20.0))
                .andExpect(jsonPath("$.predictedPrice").value(nullValue()))
                .andExpect(jsonPath("$.buyConfidenceScore").value(nullValue()))
                .andExpect(jsonPath("$.uncertaintyInterval").value(nullValue()))
                .andExpect(jsonPath("$.reliabilityScore").value(nullValue()))
                .andExpect(jsonPath("$.freshnessStatus").value("FRESH"))
                .andExpect(jsonPath("$.seriesDiscontinuous").value(false))
                .andExpect(jsonPath("$.generatedAt").value(endsWith("Z")));
    }

    @Test
    @DisplayName("30-32. Missing product -> 404, missing seller -> 404, invalid horizon -> 400")
    void errorResponsesFollowApiConventions() throws Exception {
        mockMvc.perform(get("/api/v1/intelligence/forecasts/{id}", UUID.randomUUID())
                        .with(user("testuser").roles("USER")))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/intelligence/forecasts/{id}", product.getId())
                        .param("sellerId", UUID.randomUUID().toString())
                        .with(user("testuser").roles("USER")))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/intelligence/forecasts/{id}", product.getId())
                        .param("horizonDays", "10")
                        .with(user("testuser").roles("USER")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("33. Product with insufficient eligible observations returns HTTP 200 INSUFFICIENT_DATA with null metrics")
    void insufficientDataReturns200WithNulls() throws Exception {
        mockMvc.perform(get("/api/v1/intelligence/forecasts/{id}", emptyProduct.getId())
                        .with(user("testuser").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.method").value("WINDOWED_BASELINE_PERCENTAGE"))
                .andExpect(jsonPath("$.eligibleObservationCount").value(0))
                .andExpect(jsonPath("$.percentageChange").value(nullValue()))
                .andExpect(jsonPath("$.predictedPrice").value(nullValue()))
                .andExpect(jsonPath("$.buyConfidenceScore").value(nullValue()))
                .andExpect(jsonPath("$.uncertaintyInterval").value(nullValue()))
                .andExpect(jsonPath("$.reliabilityScore").value(nullValue()));
    }

    @Test
    @DisplayName("35. Legacy analytics endpoint remains 200 OK and unaffected")
    void legacyAnalyticsEndpointRemainsUnchanged() throws Exception {
        mockMvc.perform(get("/api/v1/intelligence/analytics/{id}", product.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(product.getId().toString()));
    }

    private void saveObs(ProductEntity prod, SellerEntity seller, String usdPrice,
                         Instant observedAt, String provenance, String verification) {
        observationRepository.saveAndFlush(PriceObservationEntity.builder()
                .id(UUID.randomUUID())
                .product(prod)
                .seller(seller)
                .providerId("test-provider")
                .sourceIdentifier("src")
                .rawPrice(new BigDecimal(usdPrice))
                .rawCurrency("USD")
                .canonicalPrice(new BigDecimal(usdPrice))
                .canonicalCurrency("USD")
                .exchangeRate(BigDecimal.ONE)
                .exchangeRateSource("IDENTITY")
                .exchangeRateTimestamp(observedAt)
                .observedAt(observedAt)
                .provenanceType(provenance)
                .verificationStatus(verification)
                .idempotencyKey(UUID.randomUUID().toString().replace("-", "") + "0".repeat(32))
                .createdAt(Instant.now().truncatedTo(ChronoUnit.SECONDS))
                .build());
    }
}
