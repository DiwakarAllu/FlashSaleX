package com.flashsalex.checkout.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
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

    @Column(name = "event_payload", nullable = false, columnDefinition = "TEXT")
    private String eventPayload;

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

    public void complete(CheckoutStatus status, String reason) {
        this.status = status;
        this.failureReason = reason;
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
