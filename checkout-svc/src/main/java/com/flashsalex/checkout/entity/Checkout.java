package com.flashsalex.checkout.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(
    name = "checkouts",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_checkout_user_idempotency",
        columnNames = {"user_id", "idempotency_key"}
    ),
    indexes = @Index(
        name = "idx_checkout_recovery_due",
        columnList = "recovery_state,next_recovery_attempt_at"
    )
)
@Getter
@NoArgsConstructor
public class Checkout {

    @Id
    @Column(name = "checkout_id", nullable = false)
    private UUID checkoutId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "idempotency_key", nullable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "mock_outcome", nullable = false, length = 16)
    private String mockOutcome;

    @Column(name = "event_published", nullable = false)
    private boolean eventPublished;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private CheckoutStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "recovery_state", length = 24)
    private CheckoutRecoveryState recoveryState;

    @Column(name = "event_payload", nullable = false, columnDefinition = "TEXT")
    private String eventPayload;

    @Column(name = "inventory_finalization_payload", columnDefinition = "TEXT")
    private String inventoryFinalizationPayload;

    @Column(name = "compensation_payload", columnDefinition = "TEXT")
    private String compensationPayload;

    @Column(name = "finalization_attempts", nullable = false)
    private int finalizationAttempts;

    @Column(name = "compensation_attempts", nullable = false)
    private int compensationAttempts;

    @Column(name = "next_recovery_attempt_at")
    private Instant nextRecoveryAttemptAt;

    @Column(name = "recovery_error", length = 500)
    private String recoveryError;

    @Column(name = "compensation_required", nullable = false)
    private boolean compensationRequired;

    @Column(name = "refund_confirmed", nullable = false)
    private boolean refundConfirmed;

    @Column(name = "inventory_release_confirmed", nullable = false)
    private boolean inventoryReleaseConfirmed;

    @Column(name = "reservation_id")
    private UUID reservationId;

    @Column(name = "order_id")
    private UUID orderId;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Checkout(
        UUID checkoutId,
        Long userId,
        String idempotencyKey,
        String mockOutcome,
        String eventPayload
    ) {
        this.checkoutId = checkoutId;
        this.userId = userId;
        this.idempotencyKey = idempotencyKey;
        this.mockOutcome = mockOutcome;
        this.eventPayload = eventPayload;
        this.status = CheckoutStatus.PENDING;
        this.recoveryState = CheckoutRecoveryState.NOT_REQUIRED;
    }

    public void markProcessing(UUID reservationId) {
        this.reservationId = reservationId;
        this.status = CheckoutStatus.PROCESSING;
    }

    public void recordOrder(UUID orderId) {
        this.orderId = orderId;
        this.status = CheckoutStatus.PROCESSING;
    }

    public void recordPayment(UUID orderId, UUID paymentId) {
        this.orderId = orderId;
        this.paymentId = paymentId;
        this.status = CheckoutStatus.PROCESSING;
    }

    public void beginInventoryFinalization(String payload, Instant nextAttemptAt) {
        this.inventoryFinalizationPayload = payload;
        this.finalizationAttempts = 0;
        this.nextRecoveryAttemptAt = nextAttemptAt;
        this.recoveryState = CheckoutRecoveryState.FINALIZATION_PENDING;
    }

    public void recordFinalizationAttempt(Instant nextAttemptAt, boolean reconciliationRequired) {
        this.finalizationAttempts++;
        this.nextRecoveryAttemptAt = nextAttemptAt;
        if (reconciliationRequired) {
            this.recoveryState = CheckoutRecoveryState.RECONCILIATION_REQUIRED;
            this.status = CheckoutStatus.RECONCILIATION_REQUIRED;
        } else {
            this.recoveryState = CheckoutRecoveryState.FINALIZATION_RETRYING;
            this.status = CheckoutStatus.PROCESSING;
        }
    }

    public void recordFinalizationFailure(String reason, Instant nextAttemptAt) {
        this.recoveryError = reason;
        this.failureReason = reason;
        this.nextRecoveryAttemptAt = nextAttemptAt;
        this.recoveryState = CheckoutRecoveryState.FINALIZATION_RETRYING;
        this.status = CheckoutStatus.PROCESSING;
    }

    public void requireReconciliation(String reason, Instant nextAttemptAt) {
        this.recoveryError = reason;
        this.failureReason = reason;
        this.nextRecoveryAttemptAt = nextAttemptAt;
        this.recoveryState = CheckoutRecoveryState.RECONCILIATION_REQUIRED;
        this.status = CheckoutStatus.RECONCILIATION_REQUIRED;
    }

    public void beginCompensation(String payload, String reason, Instant nextAttemptAt) {
        this.compensationPayload = payload;
        this.compensationRequired = true;
        this.refundConfirmed = false;
        this.inventoryReleaseConfirmed = false;
        this.compensationAttempts = 0;
        this.recoveryError = reason;
        this.failureReason = reason;
        this.nextRecoveryAttemptAt = nextAttemptAt;
        this.recoveryState = CheckoutRecoveryState.COMPENSATING;
        this.status = CheckoutStatus.COMPENSATING;
    }

    public void recordCompensationAttempt(Instant nextAttemptAt, boolean reconciliationRequired) {
        this.compensationAttempts++;
        this.nextRecoveryAttemptAt = nextAttemptAt;
        if (reconciliationRequired) {
            this.recoveryState = CheckoutRecoveryState.RECONCILIATION_REQUIRED;
            this.status = CheckoutStatus.RECONCILIATION_REQUIRED;
        } else {
            this.recoveryState = CheckoutRecoveryState.COMPENSATING;
            this.status = CheckoutStatus.COMPENSATING;
        }
    }

    public void recordRecoveryError(String reason, Instant nextAttemptAt) {
        this.recoveryError = reason;
        this.nextRecoveryAttemptAt = nextAttemptAt;
    }

    public void confirmInventoryFinalization() {
        this.recoveryState = CheckoutRecoveryState.CONFIRMED;
        this.nextRecoveryAttemptAt = null;
        this.recoveryError = null;
        complete(CheckoutStatus.COMPLETED, null);
    }

    public void confirmInventoryReleaseAfterPaymentFailure() {
        this.recoveryState = CheckoutRecoveryState.RELEASED;
        this.nextRecoveryAttemptAt = null;
        this.recoveryError = null;
        complete(
            CheckoutStatus.PAYMENT_FAILED,
            failureReason == null ? "Payment was declined" : failureReason
        );
    }

    public void confirmRefund() {
        this.refundConfirmed = true;
    }

    public void confirmInventoryRelease() {
        this.inventoryReleaseConfirmed = true;
    }

    public boolean isCompensationComplete() {
        return compensationRequired && refundConfirmed && inventoryReleaseConfirmed;
    }

    public void completeCompensation() {
        this.recoveryState = CheckoutRecoveryState.COMPENSATED;
        this.nextRecoveryAttemptAt = null;
        this.recoveryError = null;
        complete(CheckoutStatus.COMPENSATED, failureReason);
    }

    public void complete(CheckoutStatus status, String reason) {
        this.status = status;
        this.failureReason = reason;
    }

    @PostLoad
    void defaultRecoveryStateForExistingRows() {
        if (recoveryState == null) {
            recoveryState = CheckoutRecoveryState.NOT_REQUIRED;
        }
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
