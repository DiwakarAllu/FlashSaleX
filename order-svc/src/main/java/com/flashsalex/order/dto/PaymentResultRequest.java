package com.flashsalex.order.dto;

import com.flashsalex.order.entity.OrderPaymentStatus;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record PaymentResultRequest(
    @NotNull(message = "Payment ID is required")
    UUID paymentId,
    @NotNull(message = "Payment status is required")
    OrderPaymentStatus status
) {}
