package com.flashsalex.order.event;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.flashsalex.order.dto.OrderResponse;
import com.flashsalex.order.entity.OrderStatus;
import com.flashsalex.order.service.OrderService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

class OrderRefundListenerTest {

    @Test
    void preservesRefundStatusInOrderPaymentRecordedEvent() {
        OrderService orderService = mock(OrderService.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        OrderChoreographyListener listener = new OrderChoreographyListener(
            orderService,
            kafkaTemplate,
            new ObjectMapper()
        );
        ReflectionTestUtils.setField(listener, "orderPaymentRecordedTopic", "order-payment-recorded");
        UUID checkoutId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        when(orderService.applyCheckoutPayment(any())).thenReturn(new OrderResponse(
            orderId,
            1001L,
            List.of(),
            new BigDecimal("19.99"),
            "USD",
            paymentId,
            OrderStatus.REFUNDED,
            LocalDateTime.now(),
            LocalDateTime.now()
        ));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
            .thenReturn(CompletableFuture.completedFuture(null));

        String payload = """
            {"eventType":"PAYMENT_REFUNDED","checkoutId":"%s","userId":1001,
             "currency":"USD","orderId":"%s","paymentId":"%s",
             "amount":19.99,"paymentStatus":"REFUNDED"}
            """.formatted(checkoutId, orderId, paymentId);
        listener.recordPayment(payload);

        verify(orderService).applyCheckoutPayment(any());
        verify(kafkaTemplate).send(
            eq("order-payment-recorded"),
            eq(checkoutId.toString()),
            org.mockito.ArgumentMatchers.contains("\"paymentStatus\":\"REFUNDED\"")
        );
    }
}
