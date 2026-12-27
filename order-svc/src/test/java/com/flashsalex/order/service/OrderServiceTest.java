package com.flashsalex.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.flashsalex.order.entity.CustomerOrder;
import com.flashsalex.order.entity.OrderPaymentStatus;
import com.flashsalex.order.entity.OrderStatus;
import com.flashsalex.order.event.CheckoutEvent;
import com.flashsalex.order.exception.OrderStateException;
import com.flashsalex.order.repository.OrderRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class OrderServiceTest {

    @Test
    void refundEventIsIdempotentAndDelayedPaymentDoesNotRestoreOrder() {
        OrderRepository repository = mock(OrderRepository.class);
        OrderService service = new OrderService(repository);
        UUID checkoutId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        CustomerOrder order = new CustomerOrder(1001L, "USD", checkoutId);
        ReflectionTestUtils.setField(order, "orderId", orderId);
        order.applyPayment(paymentId, OrderPaymentStatus.SUCCEEDED);
        when(repository.findByCheckoutIdForUpdate(checkoutId))
            .thenReturn(Optional.of(order));

        CheckoutEvent refund = event(
            checkoutId,
            orderId,
            paymentId,
            "REFUNDED"
        );
        var first = service.applyCheckoutPayment(refund);
        var retry = service.applyCheckoutPayment(refund);
        var delayedSuccess = service.applyCheckoutPayment(
            event(checkoutId, orderId, paymentId, "SUCCEEDED")
        );

        assertThat(first.status()).isEqualTo(OrderStatus.REFUNDED);
        assertThat(retry.status()).isEqualTo(OrderStatus.REFUNDED);
        assertThat(delayedSuccess.status()).isEqualTo(OrderStatus.REFUNDED);
    }

    @Test
    void refundEventCannotRefundAnUnpaidOrder() {
        OrderRepository repository = mock(OrderRepository.class);
        OrderService service = new OrderService(repository);
        UUID checkoutId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        CustomerOrder order = new CustomerOrder(1001L, "USD", checkoutId);
        ReflectionTestUtils.setField(order, "orderId", orderId);
        when(repository.findByCheckoutIdForUpdate(checkoutId))
            .thenReturn(Optional.of(order));

        assertThatThrownBy(() -> service.applyCheckoutPayment(
            event(checkoutId, orderId, paymentId, "REFUNDED")
        )).isInstanceOf(OrderStateException.class);
    }

    private CheckoutEvent event(
        UUID checkoutId,
        UUID orderId,
        UUID paymentId,
        String paymentStatus
    ) {
        return new CheckoutEvent(
            "PAYMENT_RESULT",
            checkoutId,
            1001L,
            "USD",
            "APPROVE",
            List.of(),
            null,
            orderId,
            paymentId,
            new BigDecimal("19.99"),
            paymentStatus,
            null,
            null
        );
    }
}
