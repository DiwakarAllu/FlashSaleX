package com.flashsalex.notification.event;

import com.flashsalex.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
public class OrderNotificationListener {

    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "${app.kafka.order-created-topic}")
    public void orderCreated(String payload) {
        OrderEvent event = readEvent(payload, "ORDER_CREATED");
        notificationService.recordOrderCreated(event);
    }

    @KafkaListener(topics = "${app.kafka.order-payment-recorded-topic}")
    public void paymentRecorded(String payload) {
        OrderEvent event = readEvent(payload, "ORDER_PAYMENT_RECORDED");
        if (!"SUCCEEDED".equals(event.paymentStatus())
            && !"FAILED".equals(event.paymentStatus())
            && !"REFUNDED".equals(event.paymentStatus())) {
            throw new IllegalArgumentException("Payment result event has an unsupported status");
        }
        notificationService.recordPaymentResult(event);
    }

    private OrderEvent readEvent(String payload, String expectedEventType) {
        OrderEvent event = objectMapper.readValue(payload, OrderEvent.class);
        if (!expectedEventType.equals(event.eventType())) {
            throw new IllegalArgumentException("Unexpected notification event type");
        }
        return event;
    }
}
