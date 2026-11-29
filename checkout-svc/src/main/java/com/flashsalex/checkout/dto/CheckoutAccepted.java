package com.flashsalex.checkout.dto;

import com.flashsalex.checkout.entity.CheckoutStatus;
import java.util.UUID;

public record CheckoutAccepted(UUID checkoutId, CheckoutStatus status) {}
