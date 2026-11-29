package com.flashsalex.order.repository;

import com.flashsalex.order.entity.CustomerOrder;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<CustomerOrder, UUID> {

    Optional<CustomerOrder> findByOrderIdAndUserId(UUID orderId, Long userId);

    Optional<CustomerOrder> findByCheckoutId(UUID checkoutId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select customerOrder
        from CustomerOrder customerOrder
        where customerOrder.checkoutId = :checkoutId
        """)
    Optional<CustomerOrder> findByCheckoutIdForUpdate(@Param("checkoutId") UUID checkoutId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select customerOrder
        from CustomerOrder customerOrder
        where customerOrder.orderId = :orderId
          and customerOrder.userId = :userId
        """)
    Optional<CustomerOrder> findByOrderIdAndUserIdForUpdate(
        @Param("orderId") UUID orderId,
        @Param("userId") Long userId
    );
}
