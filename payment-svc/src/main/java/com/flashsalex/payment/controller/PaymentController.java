package com.flashsalex.payment.controller;

import com.flashsalex.payment.dto.PaymentRequest;
import com.flashsalex.payment.dto.PaymentResponse;
import com.flashsalex.payment.service.PaymentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
@Validated
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping
    public ResponseEntity<PaymentResponse> processPayment(
        @RequestHeader("X-User-Id") Long userId,
        @RequestHeader("Idempotency-Key")
        @NotBlank
        @Size(max = 100)
        String idempotencyKey,
        @Valid @RequestBody PaymentRequest request
    ) {
        validateUserId(userId);
        PaymentResponse payment = paymentService.processPayment(userId, idempotencyKey, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(payment);
    }

    @GetMapping("/{paymentId}")
    public ResponseEntity<PaymentResponse> getPayment(
        @RequestHeader("X-User-Id") Long userId,
        @PathVariable UUID paymentId
    ) {
        validateUserId(userId);
        return ResponseEntity.ok(paymentService.getPayment(userId, paymentId));
    }

    private void validateUserId(Long userId) {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("X-User-Id must be a positive number");
        }
    }
}
