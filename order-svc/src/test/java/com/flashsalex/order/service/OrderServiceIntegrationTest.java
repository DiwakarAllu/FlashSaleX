package com.flashsalex.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.flashsalex.order.dto.CreateOrderItemRequest;
import com.flashsalex.order.dto.CreateOrderRequest;
import com.flashsalex.order.dto.PaymentResultRequest;
import com.flashsalex.order.entity.OrderPaymentStatus;
import com.flashsalex.order.entity.OrderStatus;
import com.flashsalex.order.event.CheckoutEvent;
import com.flashsalex.order.exception.OrderStateException;
import com.flashsalex.order.exception.ResourceNotFoundException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class OrderServiceIntegrationTest {

    @Autowired
    private OrderService orderService;

    @Test
    void createsOrderAndCalculatesTotalFromItemSnapshots() {
        var order = orderService.createOrder(1001L, createRequest());

        assertThat(order.status()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(order.totalAmount()).isEqualByComparingTo("44.98");
        assertThat(order.items()).hasSize(2);
    }

    @Test
    void paymentResultUpdatesOrderAndCanBeRepeated() {
        var order = orderService.createOrder(1001L, createRequest());
        var paymentResult = new PaymentResultRequest(
            UUID.randomUUID(),
            OrderPaymentStatus.SUCCEEDED
        );

        var placedOrder = orderService.applyPaymentResult(
            1001L,
            order.orderId(),
            paymentResult
        );
        var repeatedResult = orderService.applyPaymentResult(
            1001L,
            order.orderId(),
            paymentResult
        );

        assertThat(placedOrder.status()).isEqualTo(OrderStatus.PLACED);
        assertThat(placedOrder.paymentId()).isEqualTo(paymentResult.paymentId());
        assertThat(repeatedResult.status()).isEqualTo(OrderStatus.PLACED);
    }

    @Test
    void paymentResultCannotBeChangedAfterRecorded() {
        var order = orderService.createOrder(1001L, createRequest());
        orderService.applyPaymentResult(
            1001L,
            order.orderId(),
            new PaymentResultRequest(UUID.randomUUID(), OrderPaymentStatus.FAILED)
        );

        assertThatThrownBy(() -> orderService.applyPaymentResult(
            1001L,
            order.orderId(),
            new PaymentResultRequest(UUID.randomUUID(), OrderPaymentStatus.SUCCEEDED)
        )).isInstanceOf(OrderStateException.class);
    }

    @Test
    void orderCannotBeReadByAnotherUser() {
        var order = orderService.createOrder(1001L, createRequest());

        assertThatThrownBy(() -> orderService.getOrder(1002L, order.orderId()))
            .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void checkoutOrderCreationIsIdempotent() {
        CheckoutEvent event = checkoutEvent(UUID.randomUUID());

        var first = orderService.createCheckoutOrder(event);
        var retry = orderService.createCheckoutOrder(event);

        assertThat(retry.orderId()).isEqualTo(first.orderId());
        assertThat(retry.totalAmount()).isEqualByComparingTo("44.98");
    }

    @Test
    void checkoutPaymentEventUpdatesOrderIdempotently() {
        CheckoutEvent event = checkoutEvent(UUID.randomUUID());
        var order = orderService.createCheckoutOrder(event);
        UUID paymentId = UUID.randomUUID();
        CheckoutEvent paymentEvent = event.withOrder(
            "PAYMENT_COMPLETED",
            order.orderId(),
            order.totalAmount(),
            paymentId,
            OrderPaymentStatus.SUCCEEDED.name()
        );

        var placed = orderService.applyCheckoutPayment(paymentEvent);
        var repeated = orderService.applyCheckoutPayment(paymentEvent);

        assertThat(placed.status()).isEqualTo(OrderStatus.PLACED);
        assertThat(repeated.paymentId()).isEqualTo(paymentId);
    }

    @Test
    void checkoutRefundTransitionsPlacedOrderAndIsIdempotent() {
        CheckoutEvent event = checkoutEvent(UUID.randomUUID());
        var order = orderService.createCheckoutOrder(event);
        UUID paymentId = UUID.randomUUID();
        CheckoutEvent paymentEvent = event.withOrder(
            "PAYMENT_COMPLETED",
            order.orderId(),
            order.totalAmount(),
            paymentId,
            OrderPaymentStatus.SUCCEEDED.name()
        );
        orderService.applyCheckoutPayment(paymentEvent);

        CheckoutEvent refundEvent = paymentEvent.withOrder(
            "PAYMENT_REFUNDED",
            order.orderId(),
            order.totalAmount(),
            paymentId,
            "REFUNDED"
        );
        var refunded = orderService.applyCheckoutPayment(refundEvent);
        var repeatedRefund = orderService.applyCheckoutPayment(refundEvent);
        var delayedPayment = orderService.applyCheckoutPayment(paymentEvent);

        assertThat(refunded.status()).isEqualTo(OrderStatus.REFUNDED);
        assertThat(repeatedRefund.status()).isEqualTo(OrderStatus.REFUNDED);
        assertThat(delayedPayment.status()).isEqualTo(OrderStatus.REFUNDED);
    }

    private CheckoutEvent checkoutEvent(UUID checkoutId) {
        return new CheckoutEvent(
            "ORDER_CREATE_REQUESTED",
            checkoutId,
            1001L,
            "USD",
            "APPROVE",
            List.of(
                new CheckoutEvent.Item("product-123", 2, new BigDecimal("19.99")),
                new CheckoutEvent.Item("product-456", 1, new BigDecimal("5.00"))
            ),
            UUID.randomUUID(),
            null,
            null,
            null,
            null,
            null,
            null
        );
    }

    private CreateOrderRequest createRequest() {
        return new CreateOrderRequest(
            List.of(
                new CreateOrderItemRequest("product-123", 2, new BigDecimal("19.99")),
                new CreateOrderItemRequest("product-456", 1, new BigDecimal("5.00"))
            ),
            "USD"
        );
    }
}
