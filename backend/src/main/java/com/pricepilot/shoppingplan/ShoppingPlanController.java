package com.pricepilot.shoppingplan;

import com.pricepilot.exception.ErrorResponse;
import com.pricepilot.security.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Authenticated, BOLA-safe REST API for structured shopping plans (WU-09 / ADR-11).
 */
@RestController
@RequestMapping("/api/v1/shopping-plans")
public class ShoppingPlanController {

    private final ShoppingPlanService shoppingPlanService;

    public ShoppingPlanController(ShoppingPlanService shoppingPlanService) {
        this.shoppingPlanService = shoppingPlanService;
    }

    @PostMapping
    public ResponseEntity<ShoppingPlanResponseDTO> createPlan(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateShoppingPlanRequestDTO request) {
        validateAuthenticated(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(shoppingPlanService.createPlan(principal.getId(), request));
    }

    @GetMapping
    public ResponseEntity<Page<ShoppingPlanResponseDTO>> listPlans(
            @AuthenticationPrincipal UserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable) {
        validateAuthenticated(principal);
        return ResponseEntity.ok(shoppingPlanService.listPlans(principal.getId(), pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ShoppingPlanResponseDTO> getPlan(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal) {
        validateAuthenticated(principal);
        return ResponseEntity.ok(shoppingPlanService.getPlan(principal.getId(), id));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ShoppingPlanResponseDTO> updatePlan(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody UpdateShoppingPlanRequestDTO request) {
        validateAuthenticated(principal);
        return ResponseEntity.ok(shoppingPlanService.updatePlan(principal.getId(), id, request));
    }

    @PostMapping("/{id}/items")
    public ResponseEntity<ShoppingPlanResponseDTO> addItem(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody AddShoppingPlanItemRequestDTO request) {
        validateAuthenticated(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(shoppingPlanService.addItem(principal.getId(), id, request));
    }

    @PostMapping("/{id}/items/{itemId}/purchase")
    public ResponseEntity<ShoppingPlanResponseDTO> markItemPurchased(
            @PathVariable UUID id,
            @PathVariable UUID itemId,
            @AuthenticationPrincipal UserPrincipal principal) {
        validateAuthenticated(principal);
        return ResponseEntity.ok(shoppingPlanService.markItemPurchased(principal.getId(), id, itemId));
    }

    @DeleteMapping("/{id}/items/{itemId}")
    public ResponseEntity<ShoppingPlanResponseDTO> removeItem(
            @PathVariable UUID id,
            @PathVariable UUID itemId,
            @AuthenticationPrincipal UserPrincipal principal) {
        validateAuthenticated(principal);
        return ResponseEntity.ok(shoppingPlanService.removeItem(principal.getId(), id, itemId));
    }

    @PostMapping("/{id}/recalculate")
    public ResponseEntity<ShoppingPlanResponseDTO> recalculatePlan(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal) {
        validateAuthenticated(principal);
        return ResponseEntity.ok(shoppingPlanService.recalculatePlan(principal.getId(), id));
    }

    @ExceptionHandler(ShoppingPlanConflictException.class)
    public ResponseEntity<ErrorResponse> handleConflict(
            ShoppingPlanConflictException ex,
            HttpServletRequest request) {
        ErrorResponse body = ErrorResponse.builder()
                .timestamp(LocalDateTime.now())
                .status(HttpStatus.CONFLICT.value())
                .error(HttpStatus.CONFLICT.getReasonPhrase())
                .message(ex.getMessage())
                .path(request.getRequestURI())
                .build();
        return new ResponseEntity<>(body, HttpStatus.CONFLICT);
    }

    private void validateAuthenticated(UserPrincipal principal) {
        if (principal == null) {
            throw new AccessDeniedException("Authentication required to access shopping plans");
        }
    }
}
