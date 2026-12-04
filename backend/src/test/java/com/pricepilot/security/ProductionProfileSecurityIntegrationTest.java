package com.pricepilot.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * End-to-end integration tests verifying the live Spring HTTP Security filter chain
 * under the active 'prod' profile.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("prod")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:pricepilotproddb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE;INIT=CREATE DOMAIN IF NOT EXISTS TSVECTOR AS VARCHAR",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "pricepilot.jwt.secret=ZGV2LXNlY3JldC1rZXktbXVzdC1iZS1hdC1sZWFzdC0yNTYtYml0cy1sb25nLW90aGVyd2lzZS1qand0LXRocm93cy1leGNlcHRpb24tMTIzNDU2Nzg5MA==",
        "management.endpoints.web.exposure.include=health,info",
        "management.endpoint.prometheus.enabled=false",
        "management.metrics.export.prometheus.enabled=false",
        "management.endpoint.health.show-details=never",
        "management.endpoint.health.probes.enabled=true",
        "pricepilot.csp.connect-src-origins=https://api.pricepilot.com,https://ai.pricepilot.com,javascript:alert(1),https://example.com/path",
        "pricepilot.cors.allowed-origins=https://app.pricepilot.com"
})
@DisplayName("WU-15 Phase 2.1 — Production Profile HTTP Security Pipeline Integration Test")
public class ProductionProfileSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("Production CSP Header: Contains only normalized valid origins, no localhost, and rejects invalid inputs")
    void testProductionCspHeaderInHttpResponse() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(header().exists("Content-Security-Policy"))
                // Explicit valid origins are included
                .andExpect(header().string("Content-Security-Policy", containsString("https://api.pricepilot.com")))
                .andExpect(header().string("Content-Security-Policy", containsString("https://ai.pricepilot.com")))
                .andExpect(header().string("Content-Security-Policy", containsString("connect-src 'self' https://api.pricepilot.com https://ai.pricepilot.com;")))
                // Localhost origins are strictly absent
                .andExpect(header().string("Content-Security-Policy", not(containsString("localhost"))))
                .andExpect(header().string("Content-Security-Policy", not(containsString("8080"))))
                .andExpect(header().string("Content-Security-Policy", not(containsString("8000"))))
                // Invalid schemes and path-tainted origins are strictly filtered out
                .andExpect(header().string("Content-Security-Policy", not(containsString("javascript"))))
                .andExpect(header().string("Content-Security-Policy", not(containsString("example.com"))));
    }

    @Test
    @DisplayName("Actuator Public Health: Returns high-level status only, hides internal component details")
    void testActuatorPublicHealthHidesDetails() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")))
                .andExpect(jsonPath("$.details").doesNotExist())
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    @DisplayName("Actuator Operational Probes: Readiness and Liveness return UP for deployment health checks")
    void testActuatorProbesOperational() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")))
                .andExpect(jsonPath("$.details").doesNotExist());

        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")))
                .andExpect(jsonPath("$.details").doesNotExist());
    }

    @Test
    @DisplayName("Actuator Exposure Negative: Sensitive endpoints (/env, /beans, /configprops, /mappings) reject unauthenticated requests with 401 Unauthorized")
    void testSensitiveActuatorEndpointsRejectUnauthenticated() throws Exception {
        mockMvc.perform(get("/actuator/env"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/actuator/beans"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/actuator/configprops"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/actuator/mappings"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Actuator Exposure Negative: Sensitive endpoints reject non-admin authenticated users with 403 Forbidden")
    void testSensitiveActuatorEndpointsRejectNonAdminUsers() throws Exception {
        mockMvc.perform(get("/actuator/env").with(user("user").roles("USER")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/actuator/beans").with(user("user").roles("USER")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("CORS Regression: Explicit configured production origin receives allow-origin and allow-credentials")
    void testConfiguredProductionCorsOriginPermitted() throws Exception {
        mockMvc.perform(options("/api/v1/health")
                        .header("Origin", "https://app.pricepilot.com")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://app.pricepilot.com"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test
    @DisplayName("CORS Regression: Unconfigured external origin is NOT authorized (no Access-Control-Allow-Origin)")
    void testUnconfiguredCorsOriginRejected() throws Exception {
        mockMvc.perform(options("/api/v1/health")
                        .header("Origin", "https://evil-unauthorized.com")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }
}
