package com.flashsalex.inventory.event;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CheckoutEvent(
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
    public CheckoutEvent withType(String newEventType) {
        return new CheckoutEvent(
            newEventType, checkoutId, userId, currency, mockOutcome, items, reservationId,
            orderId, paymentId, amount, paymentStatus, reservationStatus, error
        );
    }

    public CheckoutEvent withReservation(
        String newEventType,
        UUID newReservationId,
        String newReservationStatus,
        String newError
    ) {
        return new CheckoutEvent(
            newEventType, checkoutId, userId, currency, mockOutcome, items, newReservationId,
            orderId, paymentId, amount, paymentStatus, newReservationStatus, newError
        );
    }

    public record Item(String productId, int quantity, BigDecimal unitPrice) {}
}
