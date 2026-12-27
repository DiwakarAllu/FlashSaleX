package com.flashsalex.payment.repository;

import com.flashsalex.payment.entity.Payment;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {
    Optional<Payment> findByIdempotencyKey(String idempotencyKey);

    Optional<Payment> findByPaymentIdAndUserId(UUID paymentId, Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select payment
        from Payment payment
        where payment.paymentId = :paymentId
          and payment.userId = :userId
        """)
    Optional<Payment> findByPaymentIdAndUserIdForUpdate(
        @Param("paymentId") UUID paymentId,
        @Param("userId") Long userId
    );
}
