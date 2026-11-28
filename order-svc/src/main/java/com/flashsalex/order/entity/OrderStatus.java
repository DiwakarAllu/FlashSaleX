package com.flashsalex.order.entity;

public enum OrderStatus {
    PENDING_PAYMENT,
    PLACED,
    PAYMENT_FAILED,
    SHIPPED,
    DELIVERED,
    CANCELLED,
    REFUNDED
}
