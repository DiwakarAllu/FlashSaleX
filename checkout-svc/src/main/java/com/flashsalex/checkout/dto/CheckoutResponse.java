package com.flashsalex.checkout.dto;

import com.flashsalex.checkout.entity.CheckoutRecoveryState;
import com.flashsalex.checkout.entity.CheckoutStatus;
import java.time.Instant;
import java.util.UUID;

public record CheckoutResponse(
    UUID checkoutId,
    CheckoutStatus status,
    CheckoutRecoveryState recoveryState,
    int finalizationAttempts,
    int compensationAttempts,
    boolean refundConfirmed,
    boolean inventoryReleaseConfirmed,
    String recoveryError,
    UUID orderId,
    UUID paymentId,
    String failureReason,
    Instant createdAt,
    Instant updatedAt
) {}
