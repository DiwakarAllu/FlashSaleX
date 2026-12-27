package com.flashsalex.checkout.service;

import com.flashsalex.checkout.client.CartServiceClient;
import com.flashsalex.checkout.client.CartServiceClient.CartItem;
import com.flashsalex.checkout.client.ProductServiceClient;
import com.flashsalex.checkout.dto.CheckoutAccepted;
import com.flashsalex.checkout.dto.CheckoutResponse;
import com.flashsalex.checkout.dto.CheckoutRequest;
import com.flashsalex.checkout.entity.Checkout;
import com.flashsalex.checkout.entity.CheckoutRecoveryState;
import com.flashsalex.checkout.entity.CheckoutStatus;
import com.flashsalex.checkout.event.CheckoutEvent;
import com.flashsalex.checkout.event.CheckoutRequestedEvent;
import com.flashsalex.checkout.event.CheckoutRequestedEvent.Item;
import com.flashsalex.checkout.repository.CheckoutRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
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
    @Value("${app.kafka.payment-refund-requested-topic}")
    private String paymentRefundRequestedTopic;
    @Value("${app.checkout.recovery-retry-ms:5000}")
    private long recoveryRetryMs;
    @Value("${app.checkout.reconciliation-attempt-threshold:5}")
    private int reconciliationAttemptThreshold;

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

    @Scheduled(fixedDelayString = "${app.checkout.recovery-retry-ms:5000}")
    public void retryPendingRecoveries() {
        List<Checkout> pending = checkoutRepository
            .findTop100ByRecoveryStateInAndNextRecoveryAttemptAtLessThanEqualOrderByUpdatedAtAsc(
                List.of(
                    CheckoutRecoveryState.FINALIZATION_PENDING,
                    CheckoutRecoveryState.FINALIZATION_RETRYING,
                    CheckoutRecoveryState.COMPENSATING,
                    CheckoutRecoveryState.RECONCILIATION_REQUIRED
                ),
                Instant.now()
            );
        for (Checkout checkout : pending) {
            try {
                if (checkout.isCompensationRequired()) {
                    publishCompensationAttempt(checkout);
                } else {
                    publishFinalizationAttempt(checkout, true);
                }
            } catch (CheckoutUnavailableException ex) {
                log.error("Failed to publish recovery event for checkout {}",
                    checkout.getCheckoutId(), ex);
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
        if ("REFUNDED".equals(event.paymentStatus()) && checkout.isCompensationRequired()) {
            verifyRecoveryIdentity(checkout, event);
            checkout.confirmRefund();
            completeCompensationIfReady(checkout);
            checkoutRepository.save(checkout);
            return;
        }
        if (!"SUCCEEDED".equals(event.paymentStatus())
            && !"FAILED".equals(event.paymentStatus())) {
            throw new IllegalArgumentException("Payment result has an unsupported status");
        }
        if (checkout.getRecoveryState() != CheckoutRecoveryState.NOT_REQUIRED) {
            return;
        }
        verifyRecoveryIdentity(checkout, event);
        checkout.recordPayment(event.orderId(), event.paymentId());
        CheckoutEvent finalizationEvent = event.withType("INVENTORY_FINALIZE_REQUESTED");
        checkout.beginInventoryFinalization(
            serialize(finalizationEvent),
            Instant.now().plusMillis(recoveryRetryMs)
        );
        checkoutRepository.save(checkout);
        publishFinalizationAttempt(checkout, false);
    }

    public void inventoryFinalized(CheckoutEvent event) {
        Checkout checkout = findCheckout(event.checkoutId());
        if (isTerminal(checkout.getStatus())) {
            return;
        }
        verifyRecoveryIdentity(checkout, event);
        if (checkout.isCompensationRequired()) {
            if ("REFUNDED".equals(event.paymentStatus())
                && "RELEASED".equals(event.reservationStatus())) {
                checkout.confirmInventoryRelease();
                completeCompensationIfReady(checkout);
            } else if ("CONFIRMED".equals(event.reservationStatus())) {
                String reason = "Inventory was confirmed after payment compensation began";
                markReconciliationRequired(checkout, reason);
            } else {
                String reason = event.error() == null
                    ? "Inventory release is not yet confirmed"
                    : event.error();
                checkout.recordRecoveryError(
                    reason,
                    Instant.now().plusMillis(recoveryRetryMs)
                );
            }
            checkoutRepository.save(checkout);
            return;
        }

        if ("SUCCEEDED".equals(event.paymentStatus())
            && "CONFIRMED".equals(event.reservationStatus())) {
            cartServiceClient.clearCart(checkout.getUserId());
            checkout.confirmInventoryFinalization();
            checkoutRepository.save(checkout);
            return;
        }
        if ("FAILED".equals(event.paymentStatus())
            && "RELEASED".equals(event.reservationStatus())) {
            checkout.confirmInventoryReleaseAfterPaymentFailure();
            checkoutRepository.save(checkout);
            return;
        }

        String reason = event.error() == null
            ? "Inventory finalization did not reach the expected state"
            : event.error();
        if ("SUCCEEDED".equals(event.paymentStatus())) {
            beginCompensation(checkout, event, reason);
            return;
        }
        recordFinalizationFailure(checkout, reason);
        checkoutRepository.save(checkout);
    }

    private void publishFinalizationAttempt(Checkout checkout, boolean retry) {
        int nextAttempt = checkout.getFinalizationAttempts() + 1;
        boolean reconciliationRequired = retry
            && nextAttempt >= reconciliationAttemptThreshold;
        boolean enteringReconciliation = reconciliationRequired
            && checkout.getRecoveryState() != CheckoutRecoveryState.RECONCILIATION_REQUIRED;
        checkout.recordFinalizationAttempt(
            Instant.now().plusMillis(recoveryRetryMs),
            reconciliationRequired
        );
        checkoutRepository.save(checkout);
        if (enteringReconciliation) {
            log.error(
                "Checkout {} requires inventory reconciliation after {} finalization attempts",
                checkout.getCheckoutId(),
                checkout.getFinalizationAttempts()
            );
        }
        publishPayload(
            inventoryFinalizeRequestedTopic,
            checkout.getCheckoutId(),
            checkout.getInventoryFinalizationPayload()
        );
    }

    private void recordFinalizationFailure(Checkout checkout, String reason) {
        if (checkout.getFinalizationAttempts() >= reconciliationAttemptThreshold) {
            markReconciliationRequired(checkout, reason);
            return;
        }
        checkout.recordFinalizationFailure(
            reason,
            Instant.now().plusMillis(recoveryRetryMs)
        );
    }

    private void beginCompensation(
        Checkout checkout,
        CheckoutEvent event,
        String reason
    ) {
        checkout.beginCompensation(
            serialize(event.withType("PAYMENT_REFUND_REQUESTED")),
            reason,
            Instant.now().plusMillis(recoveryRetryMs)
        );
        checkoutRepository.save(checkout);
        publishCompensationAttempt(checkout);
    }

    private void publishCompensationAttempt(Checkout checkout) {
        int nextAttempt = checkout.getCompensationAttempts() + 1;
        boolean reconciliationRequired = nextAttempt >= reconciliationAttemptThreshold;
        boolean enteringReconciliation = reconciliationRequired
            && checkout.getRecoveryState() != CheckoutRecoveryState.RECONCILIATION_REQUIRED;
        checkout.recordCompensationAttempt(
            Instant.now().plusMillis(recoveryRetryMs),
            reconciliationRequired
        );
        checkoutRepository.save(checkout);
        if (enteringReconciliation) {
            log.error(
                "Checkout {} requires compensation reconciliation after {} attempts",
                checkout.getCheckoutId(),
                checkout.getCompensationAttempts()
            );
        }

        if (!checkout.isRefundConfirmed()) {
            publishPayload(
                paymentRefundRequestedTopic,
                checkout.getCheckoutId(),
                checkout.getCompensationPayload()
            );
        }
        if (!checkout.isInventoryReleaseConfirmed()) {
            CheckoutEvent finalizationEvent = deserialize(
                checkout.getInventoryFinalizationPayload()
            );
            CheckoutEvent releaseEvent = finalizationEvent
                .withType("INVENTORY_FINALIZE_REQUESTED")
                .withPaymentStatus("REFUNDED");
            publishEvent(inventoryFinalizeRequestedTopic, releaseEvent);
        }
    }

    private void completeCompensationIfReady(Checkout checkout) {
        if (checkout.isCompensationComplete()) {
            checkout.completeCompensation();
        }
    }

    private void markReconciliationRequired(Checkout checkout, String reason) {
        boolean newIssue = checkout.getRecoveryState()
            != CheckoutRecoveryState.RECONCILIATION_REQUIRED
            || !Objects.equals(checkout.getRecoveryError(), reason);
        checkout.requireReconciliation(
            reason,
            Instant.now().plusMillis(recoveryRetryMs)
        );
        if (newIssue) {
            log.error("Checkout {} requires manual reconciliation: {}",
                checkout.getCheckoutId(), reason);
        }
    }

    private void verifyRecoveryIdentity(Checkout checkout, CheckoutEvent event) {
        if (event.orderId() == null || event.paymentId() == null
            || !event.orderId().equals(checkout.getOrderId())
            || (checkout.getPaymentId() != null
                && !event.paymentId().equals(checkout.getPaymentId()))) {
            throw new IllegalArgumentException(
                "Recovery event does not match the recorded order and payment"
            );
        }
    }

    private Checkout findCheckout(UUID checkoutId) {
        return checkoutRepository.findById(checkoutId)
            .orElseThrow(() -> new IllegalStateException("Checkout not found: " + checkoutId));
    }

    private boolean isTerminal(CheckoutStatus status) {
        return status == CheckoutStatus.COMPLETED
            || status == CheckoutStatus.PAYMENT_FAILED
            || status == CheckoutStatus.COMPENSATED
            || status == CheckoutStatus.FAILED;
    }

    private CheckoutAccepted accepted(Checkout checkout) {
        return new CheckoutAccepted(checkout.getCheckoutId(), checkout.getStatus());
    }

    private CheckoutResponse response(Checkout checkout) {
        return new CheckoutResponse(
            checkout.getCheckoutId(),
            checkout.getStatus(),
            checkout.getRecoveryState(),
            checkout.getFinalizationAttempts(),
            checkout.getCompensationAttempts(),
            checkout.isRefundConfirmed(),
            checkout.isInventoryReleaseConfirmed(),
            checkout.getRecoveryError(),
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

    private CheckoutEvent deserialize(String payload) {
        try {
            return objectMapper.readValue(payload, CheckoutEvent.class);
        } catch (RuntimeException ex) {
            throw new CheckoutUnavailableException(
                "Could not decode stored inventory finalization event",
                ex
            );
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
