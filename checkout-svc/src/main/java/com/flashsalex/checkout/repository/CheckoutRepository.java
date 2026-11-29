package com.flashsalex.checkout.repository;

import com.flashsalex.checkout.entity.Checkout;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CheckoutRepository extends JpaRepository<Checkout, UUID> {

    Optional<Checkout> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    Optional<Checkout> findByCheckoutIdAndUserId(UUID checkoutId, Long userId);

    List<Checkout> findTop100ByStatusAndEventPublishedFalseOrderByCreatedAtAsc(
        com.flashsalex.checkout.entity.CheckoutStatus status
    );

    @Modifying
    @Transactional
    @Query("update Checkout checkout set checkout.eventPublished = true "
        + "where checkout.checkoutId = :checkoutId")
    void markEventPublished(@Param("checkoutId") UUID checkoutId);
}
