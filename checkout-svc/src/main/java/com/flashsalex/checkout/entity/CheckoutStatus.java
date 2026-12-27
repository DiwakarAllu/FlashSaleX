package com.flashsalex.checkout.entity;

public enum CheckoutStatus {
    PENDING,
    PROCESSING,
    COMPLETED,
    PAYMENT_FAILED,
    COMPENSATING,
    COMPENSATED,
    RECONCILIATION_REQUIRED,
    FAILED
}
