package com.flashsalex.checkout.event;

import com.flashsalex.checkout.dto.MockPaymentOutcome;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CheckoutRequestedEvent(
    String eventType,
    UUID checkoutId,
    Long userId,
    String currency,
    MockPaymentOutcome mockOutcome,
    List<Item> items
) {
    public record Item(String productId, int quantity, BigDecimal unitPrice) {}
}
