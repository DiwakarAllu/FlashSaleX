package com.flashsalex.payment.event;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.flashsalex.payment.dto.PaymentResponse;
import com.flashsalex.payment.entity.PaymentStatus;
import com.flashsalex.payment.service.PaymentService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

class PaymentRefundListenerTest {

    @Test
    void consumesRefundCommandAndPublishesRefundedPaymentResult() {
        PaymentService paymentService = mock(PaymentService.class);
        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        PaymentChoreographyListener listener = new PaymentChoreographyListener(
            paymentService,
            kafkaTemplate,
            new ObjectMapper()
        );
        ReflectionTestUtils.setField(listener, "paymentCompletedTopic", "payment-completed");
        UUID checkoutId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        when(paymentService.refundCheckoutPayment(1001L, checkoutId, orderId, paymentId))
            .thenReturn(new PaymentResponse(
                paymentId,
                orderId,
                new BigDecimal("19.99"),
                "USD",
                PaymentStatus.REFUNDED,
                Instant.now()
            ));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
            .thenReturn(CompletableFuture.completedFuture(null));

        String payload = """
            {"eventType":"PAYMENT_REFUND_REQUESTED","checkoutId":"%s","userId":1001,
             "currency":"USD","mockOutcome":"APPROVE","orderId":"%s","paymentId":"%s",
             "amount":19.99,"paymentStatus":"SUCCEEDED"}
            """.formatted(checkoutId, orderId, paymentId);
        listener.refundPayment(payload);

        verify(paymentService).refundCheckoutPayment(1001L, checkoutId, orderId, paymentId);
        verify(kafkaTemplate).send(
            eq("payment-completed"),
            eq(checkoutId.toString()),
            org.mockito.ArgumentMatchers.contains("\"paymentStatus\":\"REFUNDED\"")
        );
    }
}
