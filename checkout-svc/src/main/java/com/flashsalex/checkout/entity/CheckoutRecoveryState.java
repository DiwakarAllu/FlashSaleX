package com.flashsalex.checkout.entity;

public enum CheckoutRecoveryState {
    NOT_REQUIRED,
    FINALIZATION_PENDING,
    FINALIZATION_RETRYING,
    COMPENSATING,
    RECONCILIATION_REQUIRED,
    CONFIRMED,
    RELEASED,
    COMPENSATED
}
