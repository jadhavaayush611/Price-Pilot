package com.pricepilot.intelligence.predictive;

import com.pricepilot.security.UserPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Authenticated REST API gateway for composite predictive intelligence (WU-10).
 * Protected by SecurityConfig's default authenticated catch-all rule.
 * <p>
 * When optional {@code sellerId} is provided, historical observations, resampled daily series,
 * and horizon forecasts/simulations are seller-filtered, whereas {@code purchaseSignal} and
 * {@code timingDecision} remain product-wide.
 */
@RestController
@RequestMapping("/api/v1/intelligence/predictive")
public class PredictiveIntelligenceController {

    private final PredictiveIntelligenceService predictiveIntelligenceService;

    public PredictiveIntelligenceController(PredictiveIntelligenceService predictiveIntelligenceService) {
        this.predictiveIntelligenceService = predictiveIntelligenceService;
    }

    @GetMapping("/{productId}")
    public ResponseEntity<PredictiveIntelligenceResponseDTO> getPredictiveIntelligence(
            @PathVariable UUID productId,
            @RequestParam(required = false) UUID sellerId,
            @RequestParam(required = false) String region,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required to access predictive intelligence");
        }
        return ResponseEntity.ok(
                predictiveIntelligenceService.getPredictiveIntelligence(productId, sellerId, region));
    }
}
