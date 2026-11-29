package com.flashsalex.checkout.event;

import com.flashsalex.checkout.service.CheckoutService;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
public class CheckoutEventListener {

    private final CheckoutService checkoutService;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "${app.kafka.inventory-reserved-topic}")
    public void inventoryReserved(String payload) {
        checkoutService.inventoryReserved(readEvent(payload));
    }

    @KafkaListener(topics = "${app.kafka.inventory-reserve-failed-topic}")
    public void inventoryReserveFailed(String payload) {
        checkoutService.inventoryReserveFailed(readEvent(payload));
    }

    @KafkaListener(topics = "${app.kafka.order-created-topic}")
    public void orderCreated(String payload) {
        checkoutService.orderCreated(readEvent(payload));
    }

    @KafkaListener(topics = "${app.kafka.order-payment-recorded-topic}")
    public void orderPaymentRecorded(String payload) {
        checkoutService.orderPaymentRecorded(readEvent(payload));
    }

    @KafkaListener(topics = "${app.kafka.inventory-finalized-topic}")
    public void inventoryFinalized(String payload) {
        checkoutService.inventoryFinalized(readEvent(payload));
    }

    private CheckoutEvent readEvent(String payload) {
        return objectMapper.readValue(payload, CheckoutEvent.class);
    }
}
