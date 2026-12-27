package com.flashsalex.payment.event;

import com.flashsalex.payment.dto.MockPaymentOutcome;
import com.flashsalex.payment.dto.PaymentRequest;
import com.flashsalex.payment.service.PaymentService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
public class PaymentChoreographyListener {

    private final PaymentService paymentService;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.payment-process-requested-topic}")
    private String paymentProcessRequestedTopic;
    @Value("${app.kafka.payment-completed-topic}")
    private String paymentCompletedTopic;
    @KafkaListener(topics = "${app.kafka.payment-process-requested-topic}")
    public void processPayment(String payload) {
        CheckoutEvent event = readEvent(payload);
        var payment = paymentService.processPayment(
            event.userId(),
            "checkout-" + event.checkoutId() + "-payment",
            new PaymentRequest(
                event.orderId(),
                event.amount(),
                event.currency(),
                MockPaymentOutcome.valueOf(event.mockOutcome())
            )
        );
        publish(paymentCompletedTopic, event.withPayment(
            "PAYMENT_COMPLETED",
            payment.paymentId(),
            payment.status().name()
        ));
    }

    @KafkaListener(topics = "${app.kafka.payment-refund-requested-topic}")
    public void refundPayment(String payload) {
        CheckoutEvent event = readEvent(payload);
        if (event.checkoutId() == null || event.userId() == null || event.orderId() == null
            || event.paymentId() == null) {
            throw new IllegalArgumentException("Refund event is missing required payment details");
        }
        var payment = paymentService.refundCheckoutPayment(
            event.userId(),
            event.checkoutId(),
            event.orderId(),
            event.paymentId()
        );
        publish(paymentCompletedTopic, event.withPayment(
            "PAYMENT_REFUNDED",
            payment.paymentId(),
            payment.status().name()
        ));
    }

    private CheckoutEvent readEvent(String payload) {
        CheckoutEvent event = objectMapper.readValue(payload, CheckoutEvent.class);
        if (event.checkoutId() == null || event.userId() == null || event.orderId() == null
            || event.amount() == null || event.currency() == null || event.mockOutcome() == null) {
            throw new IllegalArgumentException("Payment event is missing required fields");
        }
        return event;
    }

    private void publish(String topic, CheckoutEvent event) {
        try {
            kafkaTemplate.send(
                topic,
                event.checkoutId().toString(),
                objectMapper.writeValueAsString(event)
            ).get(10, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Payment event publishing interrupted", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IllegalStateException("Could not publish payment event", ex);
        }
    }
}
