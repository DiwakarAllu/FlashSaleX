package com.flashsalex.inventory.event;

import com.flashsalex.inventory.dto.ReservationItemRequest;
import com.flashsalex.inventory.dto.ReservationRequest;
import com.flashsalex.inventory.exception.InsufficientStockException;
import com.flashsalex.inventory.exception.ReservationStateException;
import com.flashsalex.inventory.exception.ResourceNotFoundException;
import com.flashsalex.inventory.service.InventoryService;
import java.util.List;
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
public class InventoryChoreographyListener {

    private final InventoryService inventoryService;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.checkout-requested-topic:flashsalex.checkout.requested}")
    private String checkoutRequestedTopic;
    @Value("${app.kafka.inventory-finalize-requested-topic:flashsalex.inventory.finalize-requested}")
    private String inventoryFinalizeRequestedTopic;
    @Value("${app.kafka.inventory-reserved-topic:flashsalex.inventory.reserved}")
    private String inventoryReservedTopic;
    @Value("${app.kafka.inventory-reserve-failed-topic:flashsalex.inventory.reserve-failed}")
    private String inventoryReserveFailedTopic;
    @Value("${app.kafka.inventory-finalized-topic:flashsalex.inventory.finalized}")
    private String inventoryFinalizedTopic;

    @KafkaListener(topics = "${app.kafka.checkout-requested-topic:flashsalex.checkout.requested}")
    public void reserve(String payload) {
        CheckoutEvent event = readEvent(payload);
        try {
            var reservation = inventoryService.reserve(
                event.userId(),
                event.checkoutId(),
                new ReservationRequest(event.items().stream()
                    .map(item -> new ReservationItemRequest(item.productId(), item.quantity()))
                    .toList())
            );
            publish(inventoryReservedTopic, event.withReservation(
                "INVENTORY_RESERVED",
                reservation.reservationId(),
                reservation.status().name(),
                null
            ));
        } catch (InsufficientStockException | ResourceNotFoundException
                 | IllegalArgumentException ex) {
            publish(inventoryReserveFailedTopic, event.withReservation(
                "INVENTORY_RESERVE_FAILED",
                null,
                "FAILED",
                ex.getMessage()
            ));
        }
    }

    @KafkaListener(
        topics = "${app.kafka.inventory-finalize-requested-topic:flashsalex.inventory.finalize-requested}"
    )
    public void finalizeReservation(String payload) {
        CheckoutEvent event = readEvent(payload);
        try {
            var reservation = inventoryService.finalizeCheckout(
                event.userId(),
                event.checkoutId(),
                event.reservationId(),
                "SUCCEEDED".equals(event.paymentStatus())
            );
            publish(inventoryFinalizedTopic, event.withReservation(
                "INVENTORY_FINALIZED",
                reservation.reservationId(),
                reservation.status().name(),
                null
            ));
        } catch (ReservationStateException | ResourceNotFoundException
                 | IllegalArgumentException ex) {
            publish(inventoryFinalizedTopic, event.withReservation(
                "INVENTORY_FINALIZED",
                event.reservationId(),
                "FAILED",
                ex.getMessage()
            ));
        }
    }

    private CheckoutEvent readEvent(String payload) {
        CheckoutEvent event = objectMapper.readValue(payload, CheckoutEvent.class);
        if (event.checkoutId() == null || event.userId() == null || event.items() == null) {
            throw new IllegalArgumentException("Checkout event is missing required fields");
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
            throw new IllegalStateException("Inventory event publishing interrupted", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IllegalStateException("Could not publish inventory event", ex);
        }
    }
}
