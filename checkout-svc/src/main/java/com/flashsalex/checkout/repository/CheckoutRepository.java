package com.flashsalex.checkout.repository;

import com.flashsalex.checkout.entity.Checkout;
import com.flashsalex.checkout.entity.CheckoutRecoveryState;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface CheckoutRepository extends JpaRepository<Checkout, UUID> {

    Optional<Checkout> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    Optional<Checkout> findByCheckoutIdAndUserId(UUID checkoutId, Long userId);

    List<Checkout> findTop100ByStatusAndEventPublishedFalseOrderByCreatedAtAsc(
        com.flashsalex.checkout.entity.CheckoutStatus status
    );

    List<Checkout> findTop100ByRecoveryStateInAndNextRecoveryAttemptAtLessThanEqualOrderByUpdatedAtAsc(
        List<CheckoutRecoveryState> recoveryStates,
        Instant nextRecoveryAttemptAt
    );

    @Modifying
    @Transactional
    @Query("update Checkout checkout set checkout.eventPublished = true "
        + "where checkout.checkoutId = :checkoutId")
    void markEventPublished(@Param("checkoutId") UUID checkoutId);
}
