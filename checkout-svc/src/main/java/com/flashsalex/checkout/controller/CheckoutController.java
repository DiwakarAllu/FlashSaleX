package com.flashsalex.checkout.controller;

import com.flashsalex.checkout.dto.CheckoutAccepted;
import com.flashsalex.checkout.dto.CheckoutResponse;
import com.flashsalex.checkout.dto.CheckoutRequest;
import com.flashsalex.checkout.service.CheckoutService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/checkouts")
@RequiredArgsConstructor
public class CheckoutController {

    private final CheckoutService checkoutService;

    @PostMapping
    public ResponseEntity<CheckoutAccepted> checkout(
        @RequestHeader("X-User-Id") Long userId,
        @RequestHeader("Idempotency-Key") String idempotencyKey,
        @Valid @RequestBody CheckoutRequest request
    ) {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("X-User-Id must be a positive number");
        }
        if (idempotencyKey.isBlank() || idempotencyKey.length() > 100) {
            throw new IllegalArgumentException(
                "Idempotency-Key must contain between 1 and 100 characters"
            );
        }
        return ResponseEntity.accepted()
            .body(checkoutService.startCheckout(userId, idempotencyKey, request));
    }

    @GetMapping("/{checkoutId}")
    public ResponseEntity<CheckoutResponse> getCheckout(
        @RequestHeader("X-User-Id") Long userId,
        @PathVariable java.util.UUID checkoutId
    ) {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("X-User-Id must be a positive number");
        }
        return ResponseEntity.ok(checkoutService.getCheckout(userId, checkoutId));
    }
}
