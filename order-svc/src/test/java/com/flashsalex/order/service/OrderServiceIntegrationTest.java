package com.flashsalex.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.flashsalex.order.dto.CreateOrderItemRequest;
import com.flashsalex.order.dto.CreateOrderRequest;
import com.flashsalex.order.dto.PaymentResultRequest;
import com.flashsalex.order.entity.OrderPaymentStatus;
import com.flashsalex.order.entity.OrderStatus;
import com.flashsalex.order.exception.OrderStateException;
import com.flashsalex.order.exception.ResourceNotFoundException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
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
