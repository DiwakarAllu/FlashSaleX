package com.flashsalex.payment.entity;

import com.flashsalex.payment.dto.MockPaymentOutcome;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "payments")
@Getter
@NoArgsConstructor
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private PaymentStatus status;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 100)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "mock_outcome", nullable = false, length = 16)
    private MockPaymentOutcome mockOutcome;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public Payment(
        UUID orderId,
        Long userId,
        BigDecimal amount,
        String currency,
        String idempotencyKey,
        MockPaymentOutcome mockOutcome
    ) {
        this.orderId = orderId;
        this.userId = userId;
        this.amount = amount;
        this.currency = currency;
        this.idempotencyKey = idempotencyKey;
        this.mockOutcome = mockOutcome;
        this.status = mockOutcome == MockPaymentOutcome.APPROVE
            ? PaymentStatus.SUCCEEDED
            : PaymentStatus.FAILED;
        this.createdAt = Instant.now();
    }

    public void refund() {
        if (status == PaymentStatus.REFUNDED) {
            return;
        }
        if (status != PaymentStatus.SUCCEEDED) {
            throw new IllegalStateException("Only a successful payment can be refunded");
        }
        status = PaymentStatus.REFUNDED;
    }
}
