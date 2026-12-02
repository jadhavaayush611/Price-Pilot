package com.pricepilot.seasonality;

import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import com.pricepilot.product.ProductEntity;
import com.pricepilot.product.ProductRepository;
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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SeasonalityApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ShoppingEventRepository shoppingEventRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private PriceObservationRepository priceObservationRepository;

    @BeforeEach
    void setUp() {
        shoppingEventRepository.saveAndFlush(ShoppingEventEntity.builder()
                .id(UUID.randomUUID())
                .eventKey("us-black-friday-2026")
                .name("Black Friday")
                .eventType(ShoppingEventType.RETAIL_SALE)
                .region(MarketRegion.US)
                .occurrenceYear(2026)
                .startTimeUtc(Instant.parse("2026-11-27T05:00:00Z"))
                .endTimeUtc(Instant.parse("2026-11-28T04:59:59Z"))
                .timezone("America/New_York")
                .targetCategories(List.of("Laptop", "Smartphone"))
                .provenanceType("CURATED_STATIC")
                .verificationStatus("VERIFIED")
                .sourceIdentifier("curated-us-retail-calendar-2026")
                .build());

        shoppingEventRepository.saveAndFlush(ShoppingEventEntity.builder()
                .id(UUID.randomUUID())
                .eventKey("in-diwali-2026")
                .name("Diwali")
                .eventType(ShoppingEventType.HOLIDAY)
                .region(MarketRegion.IN)
                .occurrenceYear(2026)
                .startTimeUtc(Instant.parse("2026-11-07T18:30:00Z"))
                .endTimeUtc(Instant.parse("2026-11-08T18:29:59Z"))
                .timezone("Asia/Kolkata")
                .targetCategories(List.of("Smartphone", "Laptop"))
                .provenanceType("CURATED_STATIC")
                .verificationStatus("VERIFIED")
                .sourceIdentifier("curated-in-gazetted-calendar-2026")
                .build());

        shoppingEventRepository.saveAndFlush(ShoppingEventEntity.builder()
                .id(UUID.randomUUID())
                .eventKey("global-new-years-day-2026")
                .name("New Year's Day")
                .eventType(ShoppingEventType.SEASONAL)
                .region(MarketRegion.GLOBAL)
                .occurrenceYear(2026)
                .startTimeUtc(Instant.parse("2026-01-01T00:00:00Z"))
                .endTimeUtc(Instant.parse("2026-01-01T23:59:59Z"))
                .timezone("UTC")
                .targetCategories(List.of("Laptop", "Smartphone"))
                .provenanceType("CURATED_STATIC")
                .verificationStatus("VERIFIED")
                .sourceIdentifier("curated-global-iso-calendar")
                .build());
    }

    @Test
    @DisplayName("Unauthenticated request rejected with 401")
    void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/intelligence/seasonality"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Omitted region defaults to GLOBAL-only calendar; US/IN include GLOBAL deterministically")
    void regionAndGlobalInclusionRules() throws Exception {
        mockMvc.perform(get("/api/v1/intelligence/seasonality")
                        .param("from", "2026-01-01T00:00:00Z")
                        .param("to", "2026-12-31T23:59:59Z")
                        .with(user("testuser").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestedRegion").value("GLOBAL"))
                .andExpect(jsonPath("$.calendarEvents", hasSize(1)))
                .andExpect(jsonPath("$.calendarEvents[0].eventKey").value("global-new-years-day-2026"))
                .andExpect(jsonPath("$.empiricalImpact").value(nullValue()));

        mockMvc.perform(get("/api/v1/intelligence/seasonality")
                        .param("region", "US")
                        .param("includeGlobal", "true")
                        .param("from", "2026-01-01T00:00:00Z")
                        .param("to", "2026-12-31T23:59:59Z")
                        .with(user("testuser").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestedRegion").value("US"))
                .andExpect(jsonPath("$.calendarEvents", hasSize(2)))
                .andExpect(jsonPath("$.calendarEvents[*].region", containsInAnyOrder("GLOBAL", "US")));

        mockMvc.perform(get("/api/v1/intelligence/seasonality")
                        .param("region", "IN")
                        .param("includeGlobal", "false")
                        .param("from", "2026-01-01T00:00:00Z")
                        .param("to", "2026-12-31T23:59:59Z")
                        .with(user("testuser").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calendarEvents", hasSize(1)))
                .andExpect(jsonPath("$.calendarEvents[0].eventKey").value("in-diwali-2026"));
    }

    @Test
    @DisplayName("Category impact returns 0.00 discount & INSUFFICIENT_OCCURRENCES while preserving calendar events")
    void noHistoricalEvidenceReturnsCalendarEventsAndZeroDiscount() throws Exception {
        mockMvc.perform(get("/api/v1/intelligence/seasonality")
                        .param("region", "US")
                        .param("category", "Laptop")
                        .param("from", "2026-01-01T00:00:00Z")
                        .param("to", "2026-12-31T23:59:59Z")
                        .with(user("testuser").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calendarEvents", hasSize(2)))
                .andExpect(jsonPath("$.empiricalImpact.category").value("Laptop"))
                .andExpect(jsonPath("$.empiricalImpact.region").value("US"))
                .andExpect(jsonPath("$.empiricalImpact.estimatedDiscountPercent").value(0.0))
                .andExpect(jsonPath("$.empiricalImpact.status").value("INSUFFICIENT_OCCURRENCES"));
    }

    @Test
    @DisplayName("Invalid region returns 400; mutation routes do not exist (405)")
    void invalidRegionAndNoMutationRoutes() throws Exception {
        mockMvc.perform(get("/api/v1/intelligence/seasonality")
                        .param("region", "INVALID")
                        .with(user("testuser").roles("USER")))
                .andExpect(status().isBadRequest());

        long countBefore = shoppingEventRepository.count();
        mockMvc.perform(post("/api/v1/intelligence/seasonality")
                        .with(user("testuser").roles("ADMIN")))
                .andExpect(status().isMethodNotAllowed());
        assertEquals(countBefore, shoppingEventRepository.count());

        for (java.lang.reflect.Method method : SeasonalityController.class.getDeclaredMethods()) {
            org.junit.jupiter.api.Assertions.assertNull(
                    method.getAnnotation(org.springframework.web.bind.annotation.PostMapping.class));
            org.junit.jupiter.api.Assertions.assertNull(
                    method.getAnnotation(org.springframework.web.bind.annotation.PutMapping.class));
            org.junit.jupiter.api.Assertions.assertNull(
                    method.getAnnotation(org.springframework.web.bind.annotation.PatchMapping.class));
            org.junit.jupiter.api.Assertions.assertNull(
                    method.getAnnotation(org.springframework.web.bind.annotation.DeleteMapping.class));
        }
    }

    @Test
    @DisplayName("End-to-end API path: region-filtered observations, multi-category BH FDR, and strict US/IN/NULL isolation")
    void endToEndRegionIsolationAndMultiCategoryBh() throws Exception {
        ProductEntity laptop = productRepository.saveAndFlush(ProductEntity.builder()
                .name("Audit Laptop")
                .brand("BrandA")
                .category("Laptop")
                .build());
        ProductEntity smartphone = productRepository.saveAndFlush(ProductEntity.builder()
                .name("Audit Phone")
                .brand("BrandB")
                .category("Smartphone")
                .build());

        // 6 historical US Black Friday events (2018-2023) + 6 IN Diwali events (2018-2023)
        for (int year = 2018; year <= 2023; year++) {
            Instant usStart = Instant.parse(year + "-11-25T05:00:00Z");
            Instant usEnd = usStart.plus(24, ChronoUnit.HOURS);
            shoppingEventRepository.saveAndFlush(ShoppingEventEntity.builder()
                    .id(UUID.randomUUID())
                    .eventKey("e2e-us-bf-" + year)
                    .name("Black Friday")
                    .eventType(ShoppingEventType.RETAIL_SALE)
                    .region(MarketRegion.US)
                    .occurrenceYear(year)
                    .startTimeUtc(usStart)
                    .endTimeUtc(usEnd)
                    .timezone("America/New_York")
                    .targetCategories(List.of("Laptop", "Smartphone"))
                    .provenanceType("CURATED_STATIC")
                    .verificationStatus("VERIFIED")
                    .sourceIdentifier("test-e2e")
                    .build());

            // US Laptop: 15% drop across all 6 years -> p = 0.03125
            saveObs(laptop, "US", "USD", new BigDecimal("100.00"), usStart.minus(12, ChronoUnit.HOURS), "LIVE", "VERIFIED");
            saveObs(laptop, "US", "USD", new BigDecimal("85.00"), usStart.plus(6, ChronoUnit.HOURS), "LIVE", "VERIFIED");

            // US Smartphone: also 15% drop across all 6 years -> p = 0.03125, BH q = 0.03125 <= 0.05
            saveObs(smartphone, "US", "USD", new BigDecimal("100.00"), usStart.minus(12, ChronoUnit.HOURS), "LIVE", "VERIFIED");
            saveObs(smartphone, "US", "USD", new BigDecimal("85.00"), usStart.plus(6, ChronoUnit.HOURS), "LIVE", "VERIFIED");

            Instant inStart = Instant.parse(year + "-11-01T18:30:00Z");
            Instant inEnd = inStart.plus(24, ChronoUnit.HOURS);
            shoppingEventRepository.saveAndFlush(ShoppingEventEntity.builder()
                    .id(UUID.randomUUID())
                    .eventKey("e2e-in-diwali-" + year)
                    .name("Diwali")
                    .eventType(ShoppingEventType.HOLIDAY)
                    .region(MarketRegion.IN)
                    .occurrenceYear(year)
                    .startTimeUtc(inStart)
                    .endTimeUtc(inEnd)
                    .timezone("Asia/Kolkata")
                    .targetCategories(List.of("Laptop", "Smartphone"))
                    .provenanceType("CURATED_STATIC")
                    .verificationStatus("VERIFIED")
                    .sourceIdentifier("test-e2e")
                    .build());

            // Put US-tagged (with INR currency) and NULL-region observations during IN Diwali -> MUST NOT enter IN!
            saveObs(laptop, "US", "INR", new BigDecimal("100.00"), inStart.minus(12, ChronoUnit.HOURS), "LIVE", "VERIFIED");
            saveObs(laptop, "US", "INR", new BigDecimal("70.00"), inStart.plus(6, ChronoUnit.HOURS), "LIVE", "VERIFIED");
            saveObs(laptop, null, "INR", new BigDecimal("100.00"), inStart.minus(10, ChronoUnit.HOURS), "LIVE", "VERIFIED");
            saveObs(laptop, null, "INR", new BigDecimal("70.00"), inStart.plus(10, ChronoUnit.HOURS), "LIVE", "VERIFIED");
        }

        // US Laptop receives empirical 15.00% discount with BH q = 0.03125
        mockMvc.perform(get("/api/v1/intelligence/seasonality")
                        .param("region", "US")
                        .param("category", "Laptop")
                        .with(user("testuser").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.empiricalImpact.region").value("US"))
                .andExpect(jsonPath("$.empiricalImpact.eligibleOccurrenceCount").value(6))
                .andExpect(jsonPath("$.empiricalImpact.estimatedDiscountPercent").value(15.0))
                .andExpect(jsonPath("$.empiricalImpact.rawPValue").value(closeTo(0.03125, 1e-6)))
                .andExpect(jsonPath("$.empiricalImpact.bhAdjustedQValue").value(closeTo(0.03125, 1e-6)))
                .andExpect(jsonPath("$.empiricalImpact.status").value("ESTIMATED_DISCOUNT"));

        // IN Laptop receives 0 eligible occurrences & 0.00 discount (US/INR and NULL observations excluded!)
        mockMvc.perform(get("/api/v1/intelligence/seasonality")
                        .param("region", "IN")
                        .param("category", "Laptop")
                        .with(user("testuser").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.empiricalImpact.region").value("IN"))
                .andExpect(jsonPath("$.empiricalImpact.eligibleOccurrenceCount").value(0))
                .andExpect(jsonPath("$.empiricalImpact.estimatedDiscountPercent").value(0.0))
                .andExpect(jsonPath("$.empiricalImpact.status").value("INSUFFICIENT_OCCURRENCES"));
    }

    private void saveObs(
            ProductEntity product,
            String marketRegion,
            String rawCurrency,
            BigDecimal canonicalPrice,
            Instant observedAt,
            String provenanceType,
            String verificationStatus) {
        UUID id = UUID.randomUUID();
        priceObservationRepository.saveAndFlush(PriceObservationEntity.builder()
                .id(id)
                .product(product)
                .providerId("e2e-provider")
                .sourceIdentifier("e2e-src")
                .rawPrice(canonicalPrice)
                .rawCurrency(rawCurrency)
                .canonicalPrice(canonicalPrice)
                .canonicalCurrency("USD")
                .exchangeRate(BigDecimal.ONE)
                .exchangeRateSource("IDENTITY")
                .exchangeRateTimestamp(observedAt)
                .observedAt(observedAt)
                .provenanceType(provenanceType)
                .verificationStatus(verificationStatus)
                .marketRegion(marketRegion)
                .idempotencyKey(id.toString().replace("-", "") + "0".repeat(32))
                .createdAt(observedAt)
                .build());
    }
}
