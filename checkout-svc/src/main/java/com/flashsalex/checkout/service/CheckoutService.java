package com.flashsalex.checkout.service;

import com.flashsalex.checkout.client.CartServiceClient;
import com.flashsalex.checkout.client.CartServiceClient.CartItem;
import com.flashsalex.checkout.client.ProductServiceClient;
import com.flashsalex.checkout.dto.CheckoutAccepted;
import com.flashsalex.checkout.dto.CheckoutResponse;
import com.flashsalex.checkout.dto.CheckoutRequest;
import com.flashsalex.checkout.entity.Checkout;
import com.flashsalex.checkout.entity.CheckoutStatus;
import com.flashsalex.checkout.event.CheckoutEvent;
import com.flashsalex.checkout.event.CheckoutRequestedEvent;
import com.flashsalex.checkout.event.CheckoutRequestedEvent.Item;
import com.flashsalex.checkout.repository.CheckoutRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
@Slf4j
public class CheckoutService {

    private static final BigDecimal MAX_ORDER_TOTAL = new BigDecimal("999999999999.99");

    private final CartServiceClient cartServiceClient;
    private final ProductServiceClient productServiceClient;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final CheckoutRepository checkoutRepository;

    @Value("${app.kafka.checkout-topic}")
    private String checkoutTopic;
    @Value("${app.kafka.order-create-requested-topic}")
    private String orderCreateRequestedTopic;
    @Value("${app.kafka.payment-process-requested-topic}")
    private String paymentProcessRequestedTopic;
    @Value("${app.kafka.inventory-finalize-requested-topic}")
    private String inventoryFinalizeRequestedTopic;

    public CheckoutAccepted startCheckout(
        Long userId,
        String idempotencyKey,
        CheckoutRequest request
    ) {
        Checkout existing = checkoutRepository
            .findByUserIdAndIdempotencyKey(userId, idempotencyKey)
            .orElse(null);
        if (existing != null) {
            if (!existing.getMockOutcome().equals(request.mockOutcome().name())) {
                throw new CheckoutConflictException(
                    "Idempotency key was already used with a different checkout request"
                );
            }
            if (existing.getStatus() == CheckoutStatus.PENDING
                && !existing.isEventPublished()) {
                publishInitialEvent(existing);
            }
            return accepted(existing);
        }

        List<Item> items = new ArrayList<>();
        String currency = null;
        for (CartItem cartItem : cartServiceClient.getCart(userId).items()) {
            if (cartItem.productId() == null || cartItem.quantity() == null
                || cartItem.quantity() < 1 || cartItem.quantity() > 10000) {
                throw new CartServiceClient.CheckoutInputException(
                    "Cart contains an invalid item"
                );
            }
            var product = productServiceClient.getProduct(cartItem.productId());
            if (currency != null && !currency.equals(product.currency())) {
                throw new CartServiceClient.CheckoutInputException(
                    "Cart contains products with different currencies"
                );
            }
            currency = product.currency();
            items.add(new Item(cartItem.productId(), cartItem.quantity(), product.price()));
        }
        BigDecimal total = items.stream()
            .map(item -> item.unitPrice().multiply(BigDecimal.valueOf(item.quantity())))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(MAX_ORDER_TOTAL) > 0) {
            throw new CartServiceClient.CheckoutInputException(
                "Order total exceeds the supported amount"
            );
        }

        UUID checkoutId = UUID.randomUUID();
        CheckoutRequestedEvent event = new CheckoutRequestedEvent(
            "CHECKOUT_REQUESTED",
            checkoutId,
            userId,
            currency,
            request.mockOutcome(),
            List.copyOf(items)
        );
        String payload = serialize(event);
        Checkout checkout = new Checkout(
            checkoutId,
            userId,
            idempotencyKey,
            request.mockOutcome().name(),
            payload
        );
        try {
            checkoutRepository.saveAndFlush(checkout);
        } catch (DataIntegrityViolationException ex) {
            Checkout duplicate = checkoutRepository
                .findByUserIdAndIdempotencyKey(userId, idempotencyKey)
                .orElseThrow(() -> ex);
            return accepted(duplicate);
        }
        publishInitialEvent(checkout);
        return accepted(checkout);
    }

    @Scheduled(fixedDelayString = "${app.checkout.pending-event-retry-ms:5000}")
    public void republishUnpublishedCheckouts() {
        List<Checkout> unpublished = checkoutRepository
            .findTop100ByStatusAndEventPublishedFalseOrderByCreatedAtAsc(
                CheckoutStatus.PENDING
            );
        for (Checkout checkout : unpublished) {
            try {
                publishInitialEvent(checkout);
            } catch (CheckoutUnavailableException ex) {
                log.error("Failed to publish checkout request {}", checkout.getCheckoutId(), ex);
            }
        }
    }

    private void publishInitialEvent(Checkout checkout) {
        publishPayload(checkoutTopic, checkout.getCheckoutId(), checkout.getEventPayload());
        checkoutRepository.markEventPublished(checkout.getCheckoutId());
    }

    public CheckoutResponse getCheckout(Long userId, UUID checkoutId) {
        Checkout checkout = checkoutRepository.findByCheckoutIdAndUserId(checkoutId, userId)
            .orElseThrow(() -> new CheckoutNotFoundException("Checkout not found"));
        return response(checkout);
    }

    public void inventoryReserved(CheckoutEvent event) {
        Checkout checkout = findCheckout(event.checkoutId());
        if (isTerminal(checkout.getStatus())) {
            return;
        }
        checkout.markProcessing(event.reservationId());
        checkoutRepository.save(checkout);
        publishEvent(orderCreateRequestedTopic, event.withType("ORDER_CREATE_REQUESTED"));
    }

    public void inventoryReserveFailed(CheckoutEvent event) {
        Checkout checkout = findCheckout(event.checkoutId());
        if (isTerminal(checkout.getStatus())) {
            return;
        }
        checkout.complete(CheckoutStatus.FAILED, event.error());
        checkoutRepository.save(checkout);
    }

    public void orderCreated(CheckoutEvent event) {
        Checkout checkout = findCheckout(event.checkoutId());
        if (isTerminal(checkout.getStatus())) {
            return;
        }
        checkout.recordOrder(event.orderId());
        checkoutRepository.save(checkout);
        publishEvent(
            paymentProcessRequestedTopic,
            event.withType("PAYMENT_PROCESS_REQUESTED")
        );
    }

    public void orderPaymentRecorded(CheckoutEvent event) {
        Checkout checkout = findCheckout(event.checkoutId());
        if (isTerminal(checkout.getStatus())) {
            return;
        }
        checkout.recordPayment(event.orderId(), event.paymentId());
        checkoutRepository.save(checkout);
        publishEvent(inventoryFinalizeRequestedTopic, event.withType("INVENTORY_FINALIZE_REQUESTED"));
    }

    public void inventoryFinalized(CheckoutEvent event) {
        Checkout checkout = findCheckout(event.checkoutId());
        if (isTerminal(checkout.getStatus())) {
            return;
        }
        CheckoutStatus status;
        String reason = event.error();
        if ("SUCCEEDED".equals(event.paymentStatus())
            && "CONFIRMED".equals(event.reservationStatus())) {
            cartServiceClient.clearCart(checkout.getUserId());
            status = CheckoutStatus.COMPLETED;
        } else if ("FAILED".equals(event.paymentStatus())
            && "RELEASED".equals(event.reservationStatus())) {
            status = CheckoutStatus.PAYMENT_FAILED;
        } else {
            status = CheckoutStatus.FAILED;
            if (reason == null) {
                reason = "Payment and inventory reservation reached inconsistent states";
            }
        }
        checkout.complete(status, reason);
        checkoutRepository.save(checkout);
    }

    private Checkout findCheckout(UUID checkoutId) {
        return checkoutRepository.findById(checkoutId)
            .orElseThrow(() -> new IllegalStateException("Checkout not found: " + checkoutId));
    }

    private boolean isTerminal(CheckoutStatus status) {
        return status == CheckoutStatus.COMPLETED
            || status == CheckoutStatus.PAYMENT_FAILED
            || status == CheckoutStatus.FAILED;
    }

    private CheckoutAccepted accepted(Checkout checkout) {
        return new CheckoutAccepted(checkout.getCheckoutId(), checkout.getStatus());
    }

    private CheckoutResponse response(Checkout checkout) {
        return new CheckoutResponse(
            checkout.getCheckoutId(),
            checkout.getStatus(),
            checkout.getOrderId(),
            checkout.getPaymentId(),
            checkout.getFailureReason(),
            checkout.getCreatedAt(),
            checkout.getUpdatedAt()
        );
    }

    private String serialize(Object event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (RuntimeException ex) {
            throw new CheckoutUnavailableException("Could not encode checkout event", ex);
        }
    }

    private void publishEvent(String topic, CheckoutEvent event) {
        publishPayload(topic, event.checkoutId(), serialize(event));
    }

    private void publishPayload(String topic, UUID checkoutId, String payload) {
        try {
            kafkaTemplate.send(topic, checkoutId.toString(), payload)
                .get(10, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new CheckoutUnavailableException("Checkout event publishing was interrupted", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new CheckoutUnavailableException("Checkout event could not be published", ex);
        }
    }

    public static class CheckoutUnavailableException extends RuntimeException {
        public CheckoutUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static class CheckoutConflictException extends RuntimeException {
        public CheckoutConflictException(String message) {
            super(message);
        }
    }

    public static class CheckoutNotFoundException extends RuntimeException {
        public CheckoutNotFoundException(String message) {
            super(message);
        }
    }
}
