package com.flashsalex.payment.dto;

import com.flashsalex.payment.entity.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(
    UUID paymentId,
    UUID orderId,
    BigDecimal amount,
    String currency,
    PaymentStatus status,
    Instant createdAt
) {}
