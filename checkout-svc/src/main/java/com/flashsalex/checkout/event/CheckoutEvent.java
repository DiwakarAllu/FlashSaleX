package com.flashsalex.checkout.event;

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
            newEventType,
            checkoutId,
            userId,
            currency,
            mockOutcome,
            items,
            reservationId,
            orderId,
            paymentId,
            amount,
            paymentStatus,
            reservationStatus,
            error
        );
    }

    public CheckoutEvent withPaymentStatus(String newPaymentStatus) {
        return new CheckoutEvent(
            eventType,
            checkoutId,
            userId,
            currency,
            mockOutcome,
            items,
            reservationId,
            orderId,
            paymentId,
            amount,
            newPaymentStatus,
            reservationStatus,
            error
        );
    }

    public CheckoutEvent withOrderId(UUID newOrderId, BigDecimal newAmount) {
        return new CheckoutEvent(
            eventType,
            checkoutId,
            userId,
            currency,
            mockOutcome,
            items,
            reservationId,
            newOrderId,
            paymentId,
            newAmount,
            paymentStatus,
            reservationStatus,
            error
        );
    }

    public CheckoutEvent withPaymentId(UUID newPaymentId, String newPaymentStatus) {
        return new CheckoutEvent(
            eventType,
            checkoutId,
            userId,
            currency,
            mockOutcome,
            items,
            reservationId,
            orderId,
            newPaymentId,
            amount,
            newPaymentStatus,
            reservationStatus,
            error
        );
    }

    public CheckoutEvent withReservationStatus(String newReservationStatus) {
        return new CheckoutEvent(
            eventType,
            checkoutId,
            userId,
            currency,
            mockOutcome,
            items,
            reservationId,
            orderId,
            paymentId,
            amount,
            paymentStatus,
            newReservationStatus,
            error
        );
    }

    public record Item(String productId, int quantity, BigDecimal unitPrice) {}
}
