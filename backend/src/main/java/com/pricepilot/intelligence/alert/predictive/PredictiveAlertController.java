package com.pricepilot.intelligence.alert.predictive;

import com.pricepilot.security.UserPrincipal;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Authenticated, BOLA-safe REST API for WU-08 predictive alerts.
 * Covered by existing {@code /api/v1/alerts/**} authentication rules in {@code SecurityConfig}.
 */
@RestController
@RequestMapping("/api/v1/alerts/predictive")
public class PredictiveAlertController {

    private final PredictiveAlertService predictiveAlertService;

    public PredictiveAlertController(PredictiveAlertService predictiveAlertService) {
        this.predictiveAlertService = predictiveAlertService;
    }

    @GetMapping
    public ResponseEntity<Page<PredictiveAlertResponseDTO>> getUserAlerts(
            @AuthenticationPrincipal UserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable) {
        validateAuthenticated(principal);
        return ResponseEntity.ok(predictiveAlertService.getUserAlerts(principal.getId(), pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<PredictiveAlertResponseDTO> getUserAlert(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal) {
        validateAuthenticated(principal);
        return ResponseEntity.ok(predictiveAlertService.getUserAlert(id, principal.getId()));
    }

    @PatchMapping("/{id}/read")
    public ResponseEntity<PredictiveAlertResponseDTO> markAsRead(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal) {
        validateAuthenticated(principal);
        return ResponseEntity.ok(predictiveAlertService.markAsRead(id, principal.getId()));
    }

    private void validateAuthenticated(UserPrincipal principal) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required to access predictive alerts");
        }
    }
}
