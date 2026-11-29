package com.flashsalex.checkout.dto;

import jakarta.validation.constraints.NotNull;

public record CheckoutRequest(
    @NotNull(message = "Mock payment outcome is required")
    MockPaymentOutcome mockOutcome
) {}
