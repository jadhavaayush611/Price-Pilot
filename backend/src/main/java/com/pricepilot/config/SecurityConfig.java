package com.pricepilot.config;

import com.pricepilot.security.CustomAccessDeniedHandler;
import com.pricepilot.security.CustomAuthenticationEntryPoint;
import com.pricepilot.security.CustomUserDetailsService;
import com.pricepilot.security.JwtAuthenticationFilter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Value("${pricepilot.cors.allowed-origins:http://localhost:5173,http://localhost:3000}")
    private List<String> allowedOrigins;

    @Value("${pricepilot.csp.connect-src-origins:}")
    private List<String> cspConnectSrcOrigins;

    @Autowired(required = false)
    private Environment environment;

    private final JwtAuthenticationFilter jwtAuthFilter;
    private final com.pricepilot.security.CorrelationIdFilter correlationIdFilter;
    private final CustomUserDetailsService userDetailsService;
    private final CustomAuthenticationEntryPoint authenticationEntryPoint;
    private final CustomAccessDeniedHandler accessDeniedHandler;

    public SecurityConfig(
            JwtAuthenticationFilter jwtAuthFilter,
            com.pricepilot.security.CorrelationIdFilter correlationIdFilter,
            CustomUserDetailsService userDetailsService,
            CustomAuthenticationEntryPoint authenticationEntryPoint,
            CustomAccessDeniedHandler accessDeniedHandler
    ) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.correlationIdFilter = correlationIdFilter;
        this.userDetailsService = userDetailsService;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    public void setCspConnectSrcOrigins(List<String> origins) {
        this.cspConnectSrcOrigins = origins;
    }

    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    public String buildCspDirectives() {
        StringBuilder sb = new StringBuilder("default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'");

        List<String> originsToApply = new ArrayList<>();
        if (cspConnectSrcOrigins != null && !cspConnectSrcOrigins.isEmpty()) {
            for (String origin : cspConnectSrcOrigins) {
                if (origin != null && !origin.isBlank()) {
                    originsToApply.add(origin.trim());
                }
            }
        }

        // In development/local profiles only, if no explicit origins are configured, permit local development backend & AI ports
        if (originsToApply.isEmpty() && isDevelopmentProfile()) {
            originsToApply.add("http://localhost:8080");
            originsToApply.add("http://localhost:8000");
        }

        for (String origin : originsToApply) {
            String validated = normalizeAndValidateCspOrigin(origin);
            if (validated != null) {
                sb.append(" ").append(validated);
            }
        }

        sb.append("; frame-ancestors 'none';");
        return sb.toString();
    }

    private boolean isDevelopmentProfile() {
        if (environment != null && environment.getActiveProfiles() != null) {
            return Arrays.stream(environment.getActiveProfiles())
                    .anyMatch(p -> "dev".equalsIgnoreCase(p) || "local".equalsIgnoreCase(p));
        }
        return false;
    }

    public static String normalizeAndValidateCspOrigin(String rawOrigin) {
        if (rawOrigin == null || rawOrigin.isBlank()) {
            return null;
        }
        String trimmed = rawOrigin.trim();
        // Prevent whitespace, quotes, delimiters, wildcards, or control chars
        if (trimmed.contains(";") || trimmed.contains("\n") || trimmed.contains("\r") ||
            trimmed.contains(" ") || trimmed.contains("\t") || trimmed.contains("\"") || trimmed.contains("'") ||
            trimmed.contains("*")) {
            return null;
        }

        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException e) {
            return null;
        }

        if (uri.isOpaque()) {
            return null;
        }

        String scheme = uri.getScheme();
        if (scheme == null) {
            return null;
        }
        String lowerScheme = scheme.toLowerCase(Locale.ROOT);
        if (!"http".equals(lowerScheme) && !"https".equals(lowerScheme)) {
            return null;
        }

        if (uri.getUserInfo() != null || uri.getRawUserInfo() != null) {
            return null;
        }

        if (uri.getQuery() != null || uri.getRawQuery() != null ||
            uri.getFragment() != null || uri.getRawFragment() != null) {
            return null;
        }

        String path = uri.getPath();
        String rawPath = uri.getRawPath();
        if (path != null && !path.isEmpty() && !"/".equals(path)) {
            return null;
        }
        if (rawPath != null && !rawPath.isEmpty() && !"/".equals(rawPath)) {
            return null;
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return null;
        }

        int port = uri.getPort();
        if (port != -1 && (port < 1 || port > 65535)) {
            return null;
        }

        String rawAuth = uri.getRawAuthority();
        if (rawAuth == null || rawAuth.isBlank() || rawAuth.contains("@") || rawAuth.contains("?") || rawAuth.contains("#") || rawAuth.contains("/")) {
            return null;
        }

        StringBuilder normalized = new StringBuilder();
        normalized.append(lowerScheme).append("://").append(host.toLowerCase(Locale.ROOT));
        if (port != -1) {
            normalized.append(":").append(port);
        }
        return normalized.toString();
    }

    public static boolean isValidCspOrigin(String origin) {
        return normalizeAndValidateCspOrigin(origin) != null;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .headers(headers -> headers
                .frameOptions(frame -> frame.deny())
                .contentSecurityPolicy(csp -> csp.policyDirectives(buildCspDirectives()))
                .referrerPolicy(referrer -> referrer.policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                .addHeaderWriter(new org.springframework.security.web.header.writers.StaticHeadersWriter("X-Content-Type-Options", "nosniff"))
                .addHeaderWriter(new org.springframework.security.web.header.writers.StaticHeadersWriter("Permissions-Policy", "geolocation=(), microphone=(), camera=()"))
            )
            .authorizeHttpRequests(auth -> auth
                // Protected User Endpoints (Saved comparisons, personalized recommendations, session history)
                .requestMatchers("/api/v1/compare/save", "/api/v1/compare/saved", "/api/v1/intelligence/saved-comparisons/**").authenticated()
                .requestMatchers(HttpMethod.DELETE, "/api/v1/compare/*").authenticated()
                .requestMatchers("/api/v1/recommendations/personalized", "/api/v1/intelligence/recommendations/personalized").authenticated()
                .requestMatchers("/api/v1/events/me").authenticated()
                .requestMatchers("/api/v1/alerts/**", "/api/v1/watchlists/**", "/api/v1/dashboard/**", "/api/v1/users/preferences/**", "/api/v1/assistant/**").authenticated()

                // Public Endpoints
                .requestMatchers("/api/v1/auth/**").permitAll()
                .requestMatchers("/api/v1/health").permitAll()
                .requestMatchers("/api/v1/search/**").permitAll()
                .requestMatchers("/api/v1/discovery/**").permitAll()
                .requestMatchers("/api/v1/alternatives/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/products/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/compare", "/api/v1/compare/*").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/compare").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/recommendations/compare", "/api/v1/intelligence/recommendations/compare").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/recommendations/**", "/api/v1/intelligence/recommendations/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/analytics/**", "/api/v1/intelligence/analytics/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/events/seller-click/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/events/**").hasRole("ADMIN")
                .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/prometheus", "/actuator/info").permitAll()
                .requestMatchers("/actuator/**").hasRole("ADMIN")
                
                // Protected Endpoints
                .requestMatchers(HttpMethod.POST, "/api/v1/products").hasAnyRole("USER", "ADMIN")
                .requestMatchers(HttpMethod.PUT, "/api/v1/products/**").hasAnyRole("USER", "ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/v1/products/**").hasAnyRole("USER", "ADMIN")
                
                // Admin Only Endpoints
                .requestMatchers("/api/v1/sellers/**").hasRole("ADMIN")
                .requestMatchers("/api/v1/prices/**").hasRole("ADMIN")
                .requestMatchers("/api/v1/datasets/**").hasRole("ADMIN")
                
                // Any other request must be authenticated
                .anyRequest().authenticated()
            )
            .exceptionHandling(exception -> exception
                .authenticationEntryPoint(authenticationEntryPoint)
                .accessDeniedHandler(accessDeniedHandler)
            )
            .authenticationProvider(authenticationProvider())
            .addFilterBefore(correlationIdFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider(userDetailsService);
        authProvider.setPasswordEncoder(passwordEncoder());
        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        configuration.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type", "Accept", "X-Requested-With", "Origin", "X-Request-ID", "X-Correlation-ID"));
        configuration.setExposedHeaders(Arrays.asList("Authorization", "X-Request-ID", "X-Correlation-ID"));
        configuration.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
