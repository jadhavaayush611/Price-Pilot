package com.pricepilot.shoppingplan;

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
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ShoppingPlanApiIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private SellerRepository sellerRepository;
    @Autowired private ProductPriceRepository productPriceRepository;
    @Autowired private PriceObservationRepository observationRepository;
    @Autowired private ShoppingPlanService shoppingPlanService;

    private UserEntity userA;
    private UserEntity userB;
    private ProductEntity product1;
    private ProductEntity product2;

    @BeforeEach
    void setUp() {
        userA = userRepository.saveAndFlush(UserEntity.builder()
                .email("wu09-a-" + UUID.randomUUID() + "@test.local")
                .password("hashed")
                .firstName("Alice")
                .lastName("Planner")
                .role(Role.USER)
                .enabled(true)
                .locked(false)
                .build());
        userB = userRepository.saveAndFlush(UserEntity.builder()
                .email("wu09-b-" + UUID.randomUUID() + "@test.local")
                .password("hashed")
                .firstName("Bob")
                .lastName("Other")
                .role(Role.USER)
                .enabled(true)
                .locked(false)
                .build());

        SellerEntity seller = sellerRepository.saveAndFlush(SellerEntity.builder()
                .name("WU09 Seller " + UUID.randomUUID())
                .websiteUrl("https://seller.example.com")
                .build());

        product1 = productRepository.saveAndFlush(ProductEntity.builder()
                .name("WU09 Noise Cancelling Headphones")
                .brand("AudioBrand")
                .category("Electronics")
                .archived(false)
                .build());

        product2 = productRepository.saveAndFlush(ProductEntity.builder()
                .name("WU09 Mechanical Keyboard")
                .brand("KeyBrand")
                .category("Electronics")
                .archived(false)
                .build());

        productPriceRepository.saveAndFlush(ProductPriceEntity.builder()
                .product(product1)
                .seller(seller)
                .currentPrice(new BigDecimal("199.99"))
                .originalPrice(new BigDecimal("249.99"))
                .discountPercentage(new BigDecimal("20.00"))
                .productUrl("https://seller.example.com/p1")
                .build());

        productPriceRepository.saveAndFlush(ProductPriceEntity.builder()
                .product(product2)
                .seller(seller)
                .currentPrice(new BigDecimal("129.99"))
                .originalPrice(new BigDecimal("149.99"))
                .discountPercentage(new BigDecimal("13.33"))
                .productUrl("https://seller.example.com/p2")
                .build());

        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        for (int i = 10; i >= 1; i--) {
            Instant observedAt = now.minus(i, ChronoUnit.DAYS);
            BigDecimal usdPrice = new BigDecimal("199.99").add(BigDecimal.valueOf(i));
            observationRepository.save(PriceObservationEntity.builder()
                    .id(UUID.randomUUID())
                    .product(product1)
                    .seller(seller)
                    .providerId("test-provider")
                    .sourceIdentifier("src")
                    .rawPrice(usdPrice)
                    .rawCurrency("USD")
                    .canonicalPrice(usdPrice)
                    .canonicalCurrency("USD")
                    .exchangeRate(BigDecimal.ONE)
                    .exchangeRateSource("IDENTITY")
                    .exchangeRateTimestamp(observedAt)
                    .observedAt(observedAt)
                    .provenanceType("LIVE")
                    .verificationStatus("VERIFIED")
                    .idempotencyKey(UUID.randomUUID().toString().replace("-", "") + "0".repeat(32))
                    .createdAt(now)
                    .build());
        }
        observationRepository.flush();
    }

    @Test
    void unauthenticatedRequestsReturn401() throws Exception {
        mockMvc.perform(get("/api/v1/shopping-plans"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/shopping-plans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unauth\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void bolaPreventsCrossUserAccessWith404() throws Exception {
        ShoppingPlanResponseDTO planA = shoppingPlanService.createPlan(
                userA.getId(), new CreateShoppingPlanRequestDTO("Alice Plan", "Private", new BigDecimal("500.00")));
        ShoppingPlanResponseDTO withItem = shoppingPlanService.addItem(
                userA.getId(), planA.id(), new AddShoppingPlanItemRequestDTO(product1.getId(), 1, new BigDecimal("180.00")));
        UUID itemId = withItem.items().get(0).id();

        Authentication authB = authFor(userB);

        mockMvc.perform(get("/api/v1/shopping-plans/" + planA.id()).with(authentication(authB)))
                .andExpect(status().isNotFound());

        mockMvc.perform(patch("/api/v1/shopping-plans/" + planA.id())
                        .with(authentication(authB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hijacked\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/shopping-plans/" + planA.id() + "/items")
                        .with(authentication(authB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"" + product2.getId() + "\",\"quantity\":1}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/shopping-plans/" + planA.id() + "/items/" + itemId + "/purchase")
                        .with(authentication(authB)))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/v1/shopping-plans/" + planA.id() + "/items/" + itemId)
                        .with(authentication(authB)))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/shopping-plans/" + planA.id() + "/recalculate")
                        .with(authentication(authB)))
                .andExpect(status().isNotFound());
    }

    @Test
    void crudDuplicateItemCrossPlanReuseAndRecalculationStatusRules() throws Exception {
        Authentication authA = authFor(userA);

        // Create plan 1 via API
        mockMvc.perform(post("/api/v1/shopping-plans")
                        .with(authentication(authA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Office Setup\",\"description\":\"Home office\",\"budgetLimit\":800.00}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.currency").value("USD"));

        // List plans
        mockMvc.perform(get("/api/v1/shopping-plans").with(authentication(authA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Office Setup"));

        ShoppingPlanResponseDTO plan1 = shoppingPlanService.createPlan(
                userA.getId(), new CreateShoppingPlanRequestDTO("Plan One", null, new BigDecimal("600.00")));
        ShoppingPlanResponseDTO plan2 = shoppingPlanService.createPlan(
                userA.getId(), new CreateShoppingPlanRequestDTO("Plan Two", null, new BigDecimal("600.00")));

        // Add product1 to plan1
        mockMvc.perform(post("/api/v1/shopping-plans/" + plan1.id() + "/items")
                        .with(authentication(authA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"" + product1.getId() + "\",\"quantity\":2,\"targetPrice\":190.00}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].quantity").value(2));

        // Duplicate product1 in plan1 -> 409
        mockMvc.perform(post("/api/v1/shopping-plans/" + plan1.id() + "/items")
                        .with(authentication(authA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"" + product1.getId() + "\",\"quantity\":1}"))
                .andExpect(status().isConflict());

        // Same product1 in plan2 -> 201
        mockMvc.perform(post("/api/v1/shopping-plans/" + plan2.id() + "/items")
                        .with(authentication(authA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":\"" + product1.getId() + "\",\"quantity\":1}"))
                .andExpect(status().isCreated());

        // Recalculate in DRAFT -> 200
        mockMvc.perform(post("/api/v1/shopping-plans/" + plan1.id() + "/recalculate")
                        .with(authentication(authA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastRecalculatedAt").isNotEmpty())
                .andExpect(jsonPath("$.totalEstimatedCost").value(399.98));

        // Transition DRAFT -> ACTIVE -> PAUSED, recalculate allowed in both
        mockMvc.perform(patch("/api/v1/shopping-plans/" + plan1.id())
                        .with(authentication(authA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(post("/api/v1/shopping-plans/" + plan1.id() + "/recalculate")
                        .with(authentication(authA)))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/shopping-plans/" + plan1.id())
                        .with(authentication(authA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PAUSED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"));

        mockMvc.perform(post("/api/v1/shopping-plans/" + plan1.id() + "/recalculate")
                        .with(authentication(authA)))
                .andExpect(status().isOk());

        // Transition PAUSED -> ACTIVE -> COMPLETED, recalculate rejected with 409
        mockMvc.perform(patch("/api/v1/shopping-plans/" + plan1.id())
                        .with(authentication(authA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/shopping-plans/" + plan1.id())
                        .with(authentication(authA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        mockMvc.perform(post("/api/v1/shopping-plans/" + plan1.id() + "/recalculate")
                        .with(authentication(authA)))
                .andExpect(status().isConflict());

        // Transition COMPLETED -> ARCHIVED, recalculate rejected with 409
        mockMvc.perform(patch("/api/v1/shopping-plans/" + plan1.id())
                        .with(authentication(authA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ARCHIVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"));

        mockMvc.perform(post("/api/v1/shopping-plans/" + plan1.id() + "/recalculate")
                        .with(authentication(authA)))
                .andExpect(status().isConflict());
    }

    private Authentication authFor(UserEntity user) {
        UserPrincipal principal = new UserPrincipal(
                user.getId(),
                user.getEmail(),
                user.getPassword(),
                user.getRole(),
                user.isEnabled(),
                !user.isLocked()
        );
        return new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }
}
