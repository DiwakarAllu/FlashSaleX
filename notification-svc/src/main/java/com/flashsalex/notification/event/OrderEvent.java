package com.flashsalex.notification.event;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record OrderEvent(
    String eventType,
    UUID checkoutId,
    Long userId,
    String currency,
    String mockOutcome,
    List<Item> items,
    UUID reservationId,
    UUID orderId,
    UUID paymentId,
    BigDecimal amount,
    String paymentStatus,
    String reservationStatus,
    String error
) {
    public record Item(String productId, int quantity, BigDecimal unitPrice) {}
}
