package com.flashsalex.order.event;

import com.flashsalex.order.entity.OrderStatus;
import com.flashsalex.order.service.OrderService;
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
public class OrderChoreographyListener {

    private final OrderService orderService;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.order-created-topic}")
    private String orderCreatedTopic;
    @Value("${app.kafka.payment-completed-topic}")
    private String paymentCompletedTopic;
    @Value("${app.kafka.order-payment-recorded-topic}")
    private String orderPaymentRecordedTopic;

    @KafkaListener(topics = "${app.kafka.order-create-requested-topic}")
    public void createOrder(String payload) {
        CheckoutEvent event = readEvent(payload);
        var order = orderService.createCheckoutOrder(event);
        publish(orderCreatedTopic, event.withOrder(
            "ORDER_CREATED",
            order.orderId(),
            order.totalAmount(),
            null,
            null
        ));
    }

    @KafkaListener(topics = "${app.kafka.payment-completed-topic}")
    public void recordPayment(String payload) {
        CheckoutEvent event = readEvent(payload);
        var order = orderService.applyCheckoutPayment(event);
        publish(orderPaymentRecordedTopic, event.withOrder(
            "ORDER_PAYMENT_RECORDED",
            order.orderId(),
            order.totalAmount(),
            event.paymentId(),
            order.status() == OrderStatus.REFUNDED
                ? "REFUNDED"
                : event.paymentStatus()
        ));
    }

    private CheckoutEvent readEvent(String payload) {
        CheckoutEvent event = objectMapper.readValue(payload, CheckoutEvent.class);
        if (event.checkoutId() == null || event.userId() == null) {
            throw new IllegalArgumentException("Checkout event is missing its identity");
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
            throw new IllegalStateException("Order event publishing interrupted", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IllegalStateException("Could not publish order event", ex);
        }
    }
}
