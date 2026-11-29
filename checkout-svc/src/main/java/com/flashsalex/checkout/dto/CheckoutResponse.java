package com.flashsalex.checkout.dto;

import com.flashsalex.checkout.entity.CheckoutStatus;
import java.time.Instant;
import java.util.UUID;

public record CheckoutResponse(
    UUID checkoutId,
    CheckoutStatus status,
    UUID orderId,
    UUID paymentId,
    String failureReason,
    Instant createdAt,
    Instant updatedAt
) {}
