package com.flashsalex.order.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "customer_orders")
@Getter
@NoArgsConstructor
public class CustomerOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "order_id")
    private UUID orderId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal totalAmount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private OrderStatus status;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "checkout_id", unique = true)
    private UUID checkoutId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderItem> items = new ArrayList<>();

    public CustomerOrder(Long userId, String currency) {
        this(userId, currency, null);
    }

    public CustomerOrder(Long userId, String currency, UUID checkoutId) {
        this.userId = userId;
        this.currency = currency;
        this.checkoutId = checkoutId;
        this.totalAmount = BigDecimal.ZERO;
        this.status = OrderStatus.PENDING_PAYMENT;
    }

    public void addItem(String productId, int quantity, BigDecimal unitPrice) {
        BigDecimal subtotal = unitPrice.multiply(BigDecimal.valueOf(quantity));
        items.add(new OrderItem(this, productId, quantity, unitPrice, subtotal));
        totalAmount = totalAmount.add(subtotal);
    }

    public void applyPayment(UUID paymentId, OrderPaymentStatus paymentStatus) {
        this.paymentId = paymentId;
        this.status = paymentStatus == OrderPaymentStatus.SUCCEEDED
            ? OrderStatus.PLACED
            : OrderStatus.PAYMENT_FAILED;
    }

    public void refundPayment() {
        this.status = OrderStatus.REFUNDED;
    }

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
