package com.pricepilot.intelligence.predictive;

import com.pricepilot.priceobservation.PriceObservationEntity;
import com.pricepilot.priceobservation.PriceObservationRepository;
import com.pricepilot.product.ProductEntity;
import com.pricepilot.product.ProductRepository;
import com.pricepilot.productprice.ProductPriceEntity;
import com.pricepilot.productprice.ProductPriceRepository;
import com.pricepilot.security.UserPrincipal;
import com.pricepilot.seller.SellerEntity;
import com.pricepilot.seller.SellerRepository;
import com.pricepilot.user.Role;
import com.pricepilot.user.UserEntity;
import com.pricepilot.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.UUID;

import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PredictiveIntelligenceApiIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private SellerRepository sellerRepository;
    @Autowired private ProductPriceRepository productPriceRepository;
    @Autowired private PriceObservationRepository observationRepository;

    private UserEntity user;
    private SellerEntity seller;
    private ProductEntity insufficientProduct;
    private ProductEntity provisionalProduct;
    private ProductEntity richProduct;

    @BeforeEach
    void setUp() {
        user = userRepository.saveAndFlush(UserEntity.builder()
                .email("wu10-" + UUID.randomUUID() + "@test.local")
                .password("hashed")
                .firstName("Pred")
                .lastName("User")
                .role(Role.USER)
                .enabled(true)
                .locked(false)
                .build());

        seller = sellerRepository.saveAndFlush(SellerEntity.builder()
                .name("WU10 Seller " + UUID.randomUUID())
                .websiteUrl("https://wu10.example.com")
                .build());

        insufficientProduct = productRepository.saveAndFlush(ProductEntity.builder()
                .name("WU10 Insufficient Product")
                .brand("BrandA")
                .category("Electronics")
                .archived(false)
                .build());

        provisionalProduct = productRepository.saveAndFlush(ProductEntity.builder()
                .name("WU10 Provisional Product")
                .brand("BrandB")
                .category("Electronics")
                .archived(false)
                .build());

        richProduct = productRepository.saveAndFlush(ProductEntity.builder()
                .name("WU10 Rich History Product")
                .brand("BrandC")
                .category("Electronics")
                .archived(false)
                .build());

        for (ProductEntity p : new ProductEntity[]{insufficientProduct, provisionalProduct, richProduct}) {
            productPriceRepository.save(ProductPriceEntity.builder()
                    .product(p)
                    .seller(seller)
                    .currentPrice(new BigDecimal("199.99"))
                    .originalPrice(new BigDecimal("249.99"))
                    .discountPercentage(new BigDecimal("20.00"))
                    .productUrl("https://wu10.example.com/" + p.getId())
                    .build());
        }
        productPriceRepository.flush();

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

        // Insufficient: 2 genuine days + 2 SIMULATED/UNVERIFIED (must not count)
        saveObs(insufficientProduct, seller, "200.00", now.minus(2, ChronoUnit.DAYS), "LIVE", "VERIFIED");
        saveObs(insufficientProduct, seller, "198.00", now.minus(1, ChronoUnit.DAYS), "LIVE", "VERIFIED");
        saveObs(insufficientProduct, seller, "150.00", now.minus(3, ChronoUnit.DAYS), "SIMULATED", "VERIFIED");
        saveObs(insufficientProduct, seller, "140.00", now.minus(4, ChronoUnit.DAYS), "LIVE", "UNVERIFIED");

        // Provisional: 4 genuine days (3 <= N < 5)
        for (int i = 4; i >= 1; i--) {
            saveObs(provisionalProduct, seller, String.valueOf(195 + i), now.minus(i, ChronoUnit.DAYS), "LIVE", "VERIFIED");
        }

        // Rich: 90 genuine days (N_train >= 30)
        for (int i = 90; i >= 1; i--) {
            BigDecimal price = BigDecimal.valueOf(220.0 - (90 - i) * 0.25);
            saveObs(richProduct, seller, price.toPlainString(), now.minus(i, ChronoUnit.DAYS), "LIVE", "VERIFIED");
        }
        observationRepository.flush();
    }

    @Test
    void unauthenticatedAndNotFoundResponses() throws Exception {
        mockMvc.perform(get("/api/v1/intelligence/predictive/" + richProduct.getId()))
                .andExpect(status().isUnauthorized());

        Authentication auth = authFor(user);
        mockMvc.perform(get("/api/v1/intelligence/predictive/" + UUID.randomUUID()).with(authentication(auth)))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/intelligence/predictive/" + richProduct.getId())
                        .param("sellerId", UUID.randomUUID().toString())
                        .with(authentication(auth)))
                .andExpect(status().isNotFound());
    }

    @Test
    void predictiveContractsForInsufficientProvisionalRichAndLegacyAnalyticsCompatibility() throws Exception {
        Authentication auth = authFor(user);

        // 1. Insufficient (N=2)
        mockMvc.perform(get("/api/v1/intelligence/predictive/" + insufficientProduct.getId())
                        .with(authentication(auth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.forecastEligibility").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.distinctGenuineDays").value(2))
                .andExpect(jsonPath("$.genuineObservationCount").value(2))
                .andExpect(jsonPath("$.horizons", hasSize(3)))
                .andExpect(jsonPath("$.horizons[0].pointForecast").value(nullValue()))
                .andExpect(jsonPath("$.horizons[0].trajectoryPoints", empty()))
                .andExpect(jsonPath("$.horizons[0].dropProbability").value(nullValue()))
                .andExpect(jsonPath("$.horizons[0].interval80").value(nullValue()))
                .andExpect(jsonPath("$.horizons[0].interval95").value(nullValue()));

        // 2. Provisional (3 <= N < 5): trajectoryPoints must be [] (not null), intervals & dropProbability null
        mockMvc.perform(get("/api/v1/intelligence/predictive/" + provisionalProduct.getId())
                        .with(authentication(auth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.forecastEligibility").value("PROVISIONAL_POINT_ONLY"))
                .andExpect(jsonPath("$.distinctGenuineDays").value(4))
                .andExpect(jsonPath("$.horizons", hasSize(3)))
                .andExpect(jsonPath("$.horizons[0].trajectoryPoints", empty()))
                .andExpect(jsonPath("$.horizons[0].interval80").value(nullValue()))
                .andExpect(jsonPath("$.horizons[0].interval95").value(nullValue()))
                .andExpect(jsonPath("$.horizons[0].dropProbability").value(nullValue()));

        // 3. Rich history (N=90): trajectories present for 7d/14d/30d, seller filter works, legacy analytics intact
        mockMvc.perform(get("/api/v1/intelligence/predictive/" + richProduct.getId())
                        .param("sellerId", seller.getId().toString())
                        .with(authentication(auth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerId").value(seller.getId().toString()))
                .andExpect(jsonPath("$.forecastEligibility").value("CONTINUOUS_CURVE_ELIGIBLE"))
                .andExpect(jsonPath("$.distinctGenuineDays").value(90))
                .andExpect(jsonPath("$.historicalObservations", hasSize(90)))
                .andExpect(jsonPath("$.dailyResampledSeries", hasSize(90)))
                .andExpect(jsonPath("$.horizons[0].horizonDays").value(7))
                .andExpect(jsonPath("$.horizons[0].pointForecast").value(not(nullValue())))
                .andExpect(jsonPath("$.horizons[0].trajectoryPoints", hasSize(7)))
                .andExpect(jsonPath("$.horizons[1].trajectoryPoints", hasSize(14)))
                .andExpect(jsonPath("$.horizons[2].trajectoryPoints", hasSize(30)))
                .andExpect(jsonPath("$.seasonality.status").isNotEmpty());

        // Legacy analytics endpoint preserved unchanged
        mockMvc.perform(get("/api/v1/intelligence/analytics/" + richProduct.getId())
                        .with(authentication(auth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(richProduct.getId().toString()))
                .andExpect(jsonPath("$.purchaseSignal").isNotEmpty());
    }

    @Test
    void repeatedCallLatencyMeetsWarmP95Target() throws Exception {
        Authentication auth = authFor(user);

        // Warmup
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(get("/api/v1/intelligence/predictive/" + richProduct.getId())
                            .with(authentication(auth)))
                    .andExpect(status().isOk());
        }

        int samples = 50;
        double[] latenciesMs = new double[samples];
        for (int i = 0; i < samples; i++) {
            long start = System.nanoTime();
            mockMvc.perform(get("/api/v1/intelligence/predictive/" + richProduct.getId())
                            .with(authentication(auth)))
                    .andExpect(status().isOk());
            latenciesMs[i] = (System.nanoTime() - start) / 1_000_000.0;
        }
        Arrays.sort(latenciesMs);
        double p50 = latenciesMs[samples / 2];
        double p95 = latenciesMs[(int) Math.ceil(samples * 0.95) - 1];
        double max = latenciesMs[samples - 1];
        System.out.printf("WU-10 Predictive Endpoint Latency (n=%d): p50=%.2f ms, p95=%.2f ms, max=%.2f ms%n",
                samples, p50, p95, max);
        assertTrue(p95 <= 200.0, "Expected p95 <= 200 ms, observed " + p95 + " ms");
    }

    private void saveObs(ProductEntity prod, SellerEntity sel, String usdPrice,
                         Instant observedAt, String provenance, String verification) {
        observationRepository.save(PriceObservationEntity.builder()
                .id(UUID.randomUUID())
                .product(prod)
                .seller(sel)
                .providerId("TEST_PROVIDER")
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

    private Authentication authFor(UserEntity u) {
        UserPrincipal principal = new UserPrincipal(
                u.getId(), u.getEmail(), u.getPassword(), u.getRole(), u.isEnabled(), !u.isLocked());
        return new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }
}
