package com.flashsalex.order.controller;

import com.flashsalex.order.dto.CreateOrderRequest;
import com.flashsalex.order.dto.OrderResponse;
import com.flashsalex.order.dto.PaymentResultRequest;
import com.flashsalex.order.service.OrderService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(
        @RequestHeader("X-User-Id") Long userId,
        @Valid @RequestBody CreateOrderRequest request
    ) {
        validateUserId(userId);
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(orderService.createOrder(userId, request));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderResponse> getOrder(
        @RequestHeader("X-User-Id") Long userId,
        @PathVariable UUID orderId
    ) {
        validateUserId(userId);
        return ResponseEntity.ok(orderService.getOrder(userId, orderId));
    }

    @PostMapping("/{orderId}/payment-result")
    public ResponseEntity<OrderResponse> applyPaymentResult(
        @RequestHeader("X-User-Id") Long userId,
        @PathVariable UUID orderId,
        @Valid @RequestBody PaymentResultRequest request
    ) {
        validateUserId(userId);
        return ResponseEntity.ok(orderService.applyPaymentResult(userId, orderId, request));
    }

    private void validateUserId(Long userId) {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("X-User-Id must be a positive number");
        }
    }
}
