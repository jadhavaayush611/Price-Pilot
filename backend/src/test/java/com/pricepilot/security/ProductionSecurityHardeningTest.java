package com.pricepilot.security;

import com.pricepilot.config.SecurityConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DisplayName("WU-15 Phase 2 — Production Security Hardening Verification")
public class ProductionSecurityHardeningTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SecurityConfig securityConfig;

    @Nested
    @DisplayName("Strict URI-Based CSP Origin Validation Tests (12 Canonical Inputs)")
    class CspOriginValidationTests {

        @Test
        @DisplayName("1. https://app.pricepilot.com -> Valid HTTPS origin accepted")
        void testValidHttpsOriginAccepted() {
            assertEquals("https://app.pricepilot.com",
                    SecurityConfig.normalizeAndValidateCspOrigin("https://app.pricepilot.com"));
            assertTrue(SecurityConfig.isValidCspOrigin("https://app.pricepilot.com"));
        }

        @Test
        @DisplayName("2. http://localhost:8080 -> Valid HTTP origin accepted")
        void testValidHttpOriginAccepted() {
            assertEquals("http://localhost:8080",
                    SecurityConfig.normalizeAndValidateCspOrigin("http://localhost:8080"));
            assertTrue(SecurityConfig.isValidCspOrigin("http://localhost:8080"));
        }

        @Test
        @DisplayName("3. javascript:alert(1) -> Non-HTTP scheme rejected")
        void testJavascriptSchemeRejected() {
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("javascript:alert(1)"));
            assertFalse(SecurityConfig.isValidCspOrigin("javascript:alert(1)"));
        }

        @Test
        @DisplayName("4. data:text/html,test -> Opaque data URI rejected")
        void testDataUriRejected() {
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("data:text/html,test"));
            assertFalse(SecurityConfig.isValidCspOrigin("data:text/html,test"));
        }

        @Test
        @DisplayName("5. https://example.com/path -> Path in origin rejected")
        void testOriginWithPathRejected() {
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("https://example.com/path"));
            assertFalse(SecurityConfig.isValidCspOrigin("https://example.com/path"));
        }

        @Test
        @DisplayName("6. https://example.com?x=1 -> Query string rejected")
        void testOriginWithQueryRejected() {
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("https://example.com?x=1"));
            assertFalse(SecurityConfig.isValidCspOrigin("https://example.com?x=1"));
        }

        @Test
        @DisplayName("7. https://example.com#fragment -> Fragment rejected")
        void testOriginWithFragmentRejected() {
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("https://example.com#fragment"));
            assertFalse(SecurityConfig.isValidCspOrigin("https://example.com#fragment"));
        }

        @Test
        @DisplayName("8. https://user:pass@example.com -> Userinfo rejected")
        void testOriginWithUserinfoRejected() {
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("https://user:pass@example.com"));
            assertFalse(SecurityConfig.isValidCspOrigin("https://user:pass@example.com"));
        }

        @Test
        @DisplayName("9. https://*.example.com -> Wildcard host rejected")
        void testWildcardOriginRejected() {
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("https://*.example.com"));
            assertFalse(SecurityConfig.isValidCspOrigin("https://*.example.com"));
        }

        @Test
        @DisplayName("10. https://example.com; script-src * -> Directive injection rejected")
        void testDirectiveInjectionRejected() {
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("https://example.com; script-src *"));
            assertFalse(SecurityConfig.isValidCspOrigin("https://example.com; script-src *"));
        }

        @Test
        @DisplayName("11. https://example.com followed by CRLF injection -> Header injection rejected")
        void testCrlfInjectionRejected() {
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("https://example.com\r\nX-Injected: 1"));
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("https://example.com\nX-Injected: 1"));
            assertFalse(SecurityConfig.isValidCspOrigin("https://example.com\r\nX-Injected: 1"));
        }

        @Test
        @DisplayName("12. https://example.com:invalid -> Non-numeric port rejected")
        void testNonNumericPortRejected() {
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("https://example.com:invalid"));
            assertFalse(SecurityConfig.isValidCspOrigin("https://example.com:invalid"));
        }

        @Test
        @DisplayName("Edge Case: Port out of range (0, 65536) rejected")
        void testPortRangeValidation() {
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("https://example.com:0"));
            assertNull(SecurityConfig.normalizeAndValidateCspOrigin("https://example.com:65536"));
            assertEquals("https://example.com:65535", SecurityConfig.normalizeAndValidateCspOrigin("https://example.com:65535"));
            assertEquals("https://example.com:1", SecurityConfig.normalizeAndValidateCspOrigin("https://example.com:1"));
        }

        @Test
        @DisplayName("Edge Case: IPv6 literal origin safely handled")
        void testIpv6OriginHandled() {
            assertEquals("http://[::1]:8080", SecurityConfig.normalizeAndValidateCspOrigin("http://[::1]:8080"));
            assertEquals("http://[::1]", SecurityConfig.normalizeAndValidateCspOrigin("http://[::1]"));
        }
    }

    @Nested
    @DisplayName("Profile-Specific CSP Behavior Tests")
    class ProfileCspBehaviorTests {

        @Test
        @DisplayName("No active profile -> strictly defaults to 'self' without localhost origins")
        void testNoActiveProfileDefaultsToSelfOnly() {
            SecurityConfig testConfig = new SecurityConfig(null, null, null, null, null);
            MockEnvironment emptyEnv = new MockEnvironment(); // No active profiles
            testConfig.setEnvironment(emptyEnv);
            testConfig.setCspConnectSrcOrigins(List.of());

            String directives = testConfig.buildCspDirectives();

            assertTrue(directives.contains("connect-src 'self';"), "Must end with connect-src 'self';");
            assertFalse(directives.contains("localhost"), "No active profile must never permit localhost");
        }

        @Test
        @DisplayName("Production profile ('prod', 'production') -> strictly 'self' without localhost")
        void testProductionProfileDoesNotContainLocalhost() {
            for (String profile : List.of("prod", "production")) {
                SecurityConfig testConfig = new SecurityConfig(null, null, null, null, null);
                MockEnvironment prodEnv = new MockEnvironment();
                prodEnv.setActiveProfiles(profile);
                testConfig.setEnvironment(prodEnv);
                testConfig.setCspConnectSrcOrigins(List.of());

                String directives = testConfig.buildCspDirectives();

                assertTrue(directives.contains("connect-src 'self';"), "Profile " + profile + " must have connect-src 'self';");
                assertFalse(directives.contains("localhost"), "Profile " + profile + " must never contain localhost");
            }
        }

        @Test
        @DisplayName("Explicit development profile ('dev', 'local') -> permits localhost when unconfigured")
        void testDevelopmentProfilePermitsLocalhostWhenUnconfigured() {
            for (String profile : List.of("dev", "local")) {
                SecurityConfig testConfig = new SecurityConfig(null, null, null, null, null);
                MockEnvironment devEnv = new MockEnvironment();
                devEnv.setActiveProfiles(profile);
                testConfig.setEnvironment(devEnv);
                testConfig.setCspConnectSrcOrigins(List.of());

                String directives = testConfig.buildCspDirectives();

                assertTrue(directives.contains("http://localhost:8080"), "Profile " + profile + " must include localhost:8080");
                assertTrue(directives.contains("http://localhost:8000"), "Profile " + profile + " must include localhost:8000");
            }
        }

        @Test
        @DisplayName("Other non-dev profile ('staging', 'qa') -> strictly 'self' without localhost")
        void testOtherNonDevProfileDoesNotPermitLocalhost() {
            SecurityConfig testConfig = new SecurityConfig(null, null, null, null, null);
            MockEnvironment stagingEnv = new MockEnvironment();
            stagingEnv.setActiveProfiles("staging");
            testConfig.setEnvironment(stagingEnv);
            testConfig.setCspConnectSrcOrigins(List.of());

            String directives = testConfig.buildCspDirectives();

            assertTrue(directives.contains("connect-src 'self';"));
            assertFalse(directives.contains("localhost"));
        }
    }

    @Nested
    @DisplayName("Actuator and HTTP Headers Baseline Verification")
    class ActuatorAndHeadersTests {

        @Test
        @DisplayName("Live HTTP response contains required protective security headers")
        void testLiveHttpResponseContainsProtectiveHeaders() throws Exception {
            mockMvc.perform(get("/api/v1/health"))
                    .andExpect(status().isOk())
                    .andExpect(header().exists("Content-Security-Policy"))
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(header().string("X-Frame-Options", "DENY"))
                    .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                    .andExpect(header().string("Permissions-Policy", "geolocation=(), microphone=(), camera=()"));
        }

        @Test
        @DisplayName("Health probes operational without leaking component details")
        void testHealthProbesOperational() throws Exception {
            mockMvc.perform(get("/actuator/health/liveness"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"));

            mockMvc.perform(get("/actuator/health/readiness"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"));
        }
    }
}
