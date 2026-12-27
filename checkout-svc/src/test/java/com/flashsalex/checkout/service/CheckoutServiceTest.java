package com.flashsalex.checkout.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;

import com.flashsalex.checkout.client.CartServiceClient;
import com.flashsalex.checkout.client.ProductServiceClient;
import com.flashsalex.checkout.dto.CheckoutRequest;
import com.flashsalex.checkout.dto.MockPaymentOutcome;
import com.flashsalex.checkout.entity.Checkout;
import com.flashsalex.checkout.entity.CheckoutRecoveryState;
import com.flashsalex.checkout.entity.CheckoutStatus;
import com.flashsalex.checkout.event.CheckoutEvent;
import com.flashsalex.checkout.repository.CheckoutRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

class CheckoutServiceTest {

    private final CartServiceClient cartServiceClient = org.mockito.Mockito.mock(
        CartServiceClient.class
    );
    private final ProductServiceClient productServiceClient = org.mockito.Mockito.mock(
        ProductServiceClient.class
    );
    private final KafkaTemplate<String, String> kafkaTemplate = org.mockito.Mockito.mock(
        KafkaTemplate.class
    );
    private final CheckoutRepository checkoutRepository = mock(CheckoutRepository.class);
    private final CheckoutService checkoutService = new CheckoutService(
        cartServiceClient,
        productServiceClient,
        kafkaTemplate,
        new ObjectMapper(),
        checkoutRepository
    );

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(
            checkoutService,
            "checkoutTopic",
            "flashsalex.checkout.requested"
        );
        ReflectionTestUtils.setField(
            checkoutService,
            "orderCreateRequestedTopic",
            "flashsalex.order.create-requested"
        );
        ReflectionTestUtils.setField(
            checkoutService,
            "paymentProcessRequestedTopic",
            "flashsalex.payment.process-requested"
        );
        ReflectionTestUtils.setField(
            checkoutService,
            "inventoryFinalizeRequestedTopic",
            "flashsalex.inventory.finalize-requested"
        );
        ReflectionTestUtils.setField(
            checkoutService,
            "paymentRefundRequestedTopic",
            "flashsalex.payment.refund-requested"
        );
        ReflectionTestUtils.setField(checkoutService, "recoveryRetryMs", 5000L);
        ReflectionTestUtils.setField(checkoutService, "reconciliationAttemptThreshold", 5);
    }

    @Test
    void refreshesCartPricesAndPublishesCheckoutEvent() {
        when(checkoutRepository.findByUserIdAndIdempotencyKey(1001L, "request-1"))
            .thenReturn(java.util.Optional.empty());
        when(checkoutRepository.saveAndFlush(any(Checkout.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));
        when(cartServiceClient.getCart(1001L)).thenReturn(
            new CartServiceClient.Cart(
                List.of(new CartServiceClient.CartItem("product-123", 2))
            )
        );
        when(productServiceClient.getProduct("product-123")).thenReturn(
            new ProductServiceClient.Product(
                "product-123",
                "Phone",
                new BigDecimal("19.99"),
                "USD",
                true
            )
        );
        when(kafkaTemplate.send(eq("flashsalex.checkout.requested"), anyString(), anyString()))
            .thenReturn(CompletableFuture.completedFuture(null));

        var result = checkoutService.startCheckout(
            1001L,
            "request-1",
            new CheckoutRequest(MockPaymentOutcome.APPROVE)
        );

        assertThat(result.status().name()).isEqualTo("PENDING");
        assertThat(result.checkoutId()).isNotNull();
        verify(kafkaTemplate).send(
            eq("flashsalex.checkout.requested"),
            eq(result.checkoutId().toString()),
            org.mockito.ArgumentMatchers.contains("\"unitPrice\":19.99")
        );
    }

    @Test
    void completesSagaAfterOrderPaymentAndInventoryEvents() {
        UUID checkoutId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        Checkout checkout = new Checkout(
            checkoutId,
            1001L,
            "checkout-1",
            "APPROVE",
            "{}"
        );
        when(checkoutRepository.findById(checkoutId)).thenReturn(Optional.of(checkout));
        when(checkoutRepository.findByCheckoutIdAndUserId(checkoutId, 1001L))
            .thenReturn(Optional.of(checkout));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
            .thenReturn(CompletableFuture.completedFuture(null));

        CheckoutEvent inventoryReserved = new CheckoutEvent(
            "INVENTORY_RESERVED",
            checkoutId,
            1001L,
            "USD",
            "APPROVE",
            List.of(new CheckoutEvent.Item("product-123", 1, new BigDecimal("19.99"))),
            reservationId,
            null,
            null,
            null,
            null,
            "ACTIVE",
            null
        );
        checkoutService.inventoryReserved(inventoryReserved);
        checkoutService.orderCreated(inventoryReserved.withType("ORDER_CREATED")
            .withOrderId(orderId, new BigDecimal("19.99")));
        checkoutService.orderPaymentRecorded(inventoryReserved
            .withOrderId(orderId, new BigDecimal("19.99"))
            .withPaymentId(paymentId, "SUCCEEDED"));
        checkoutService.inventoryFinalized(inventoryReserved
            .withOrderId(orderId, new BigDecimal("19.99"))
            .withPaymentId(paymentId, "SUCCEEDED")
            .withReservationStatus("CONFIRMED"));

        var result = checkoutService.getCheckout(1001L, checkoutId);

        assertThat(result.status()).isEqualTo(CheckoutStatus.COMPLETED);
        assertThat(result.orderId()).isEqualTo(orderId);
        assertThat(result.paymentId()).isEqualTo(paymentId);
        verify(cartServiceClient).clearCart(1001L);
    }

    @Test
    void failedInventoryFinalizationStartsDurableRefundAndReleaseCompensation() {
        UUID checkoutId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        Checkout checkout = new Checkout(checkoutId, 1001L, "checkout-2", "APPROVE", "{}");
        checkout.markProcessing(reservationId);
        checkout.recordOrder(orderId);
        when(checkoutRepository.findById(checkoutId)).thenReturn(Optional.of(checkout));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
            .thenReturn(CompletableFuture.completedFuture(null));

        CheckoutEvent paymentRecorded = new CheckoutEvent(
            "ORDER_PAYMENT_RECORDED",
            checkoutId,
            1001L,
            "USD",
            "APPROVE",
            List.of(new CheckoutEvent.Item("product-123", 1, new BigDecimal("19.99"))),
            reservationId,
            orderId,
            paymentId,
            new BigDecimal("19.99"),
            "SUCCEEDED",
            "ACTIVE",
            null
        );
        checkoutService.orderPaymentRecorded(paymentRecorded);
        checkoutService.inventoryFinalized(
            paymentRecorded.withType("INVENTORY_FINALIZED")
                .withReservationStatus("FAILED")
        );

        assertThat(checkout.getStatus()).isEqualTo(CheckoutStatus.COMPENSATING);
        assertThat(checkout.getRecoveryState()).isEqualTo(CheckoutRecoveryState.COMPENSATING);
        assertThat(checkout.isCompensationRequired()).isTrue();
        assertThat(checkout.getCompensationAttempts()).isEqualTo(1);

        ArgumentCaptor<String> refundPayload = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(
            eq("flashsalex.payment.refund-requested"),
            eq(checkoutId.toString()),
            refundPayload.capture()
        );
        assertThat(refundPayload.getValue())
            .contains("\"eventType\":\"PAYMENT_REFUND_REQUESTED\"");

        verify(kafkaTemplate).send(
            eq("flashsalex.inventory.finalize-requested"),
            eq(checkoutId.toString()),
            org.mockito.ArgumentMatchers.contains("\"paymentStatus\":\"REFUNDED\"")
        );
    }

    @Test
    void refundAndInventoryReleaseResultsCompleteCompensationOnlyWhenBothArrive() {
        UUID checkoutId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        Checkout checkout = new Checkout(checkoutId, 1001L, "checkout-3", "APPROVE", "{}");
        checkout.markProcessing(reservationId);
        checkout.recordOrder(orderId);
        checkout.recordPayment(orderId, paymentId);
        checkout.beginCompensation(
            "{}",
            "Inventory finalization failed",
            java.time.Instant.now().plusSeconds(5)
        );
        when(checkoutRepository.findById(checkoutId)).thenReturn(Optional.of(checkout));

        CheckoutEvent refundResult = new CheckoutEvent(
            "ORDER_PAYMENT_RECORDED",
            checkoutId,
            1001L,
            "USD",
            "APPROVE",
            List.of(new CheckoutEvent.Item("product-123", 1, new BigDecimal("19.99"))),
            reservationId,
            orderId,
            paymentId,
            new BigDecimal("19.99"),
            "REFUNDED",
            "ACTIVE",
            null
        );
        checkoutService.orderPaymentRecorded(refundResult);

        assertThat(checkout.isRefundConfirmed()).isTrue();
        assertThat(checkout.getStatus()).isEqualTo(CheckoutStatus.COMPENSATING);

        checkoutService.inventoryFinalized(
            refundResult.withType("INVENTORY_FINALIZED")
                .withReservationStatus("RELEASED")
        );

        assertThat(checkout.isInventoryReleaseConfirmed()).isTrue();
        assertThat(checkout.getStatus()).isEqualTo(CheckoutStatus.COMPENSATED);
        assertThat(checkout.getRecoveryState()).isEqualTo(CheckoutRecoveryState.COMPENSATED);
    }

    @Test
    void scheduledRecoveryRepublishesPersistedFinalizationCommand() {
        UUID checkoutId = UUID.randomUUID();
        Checkout checkout = new Checkout(checkoutId, 1001L, "checkout-4", "APPROVE", "{}");
        checkout.beginInventoryFinalization("durable-finalization-payload", Instant.now());
        ReflectionTestUtils.setField(checkoutService, "reconciliationAttemptThreshold", 1);
        when(checkoutRepository
            .findTop100ByRecoveryStateInAndNextRecoveryAttemptAtLessThanEqualOrderByUpdatedAtAsc(
                org.mockito.ArgumentMatchers.anyList(),
                org.mockito.ArgumentMatchers.any(Instant.class)
            )).thenReturn(List.of(checkout));
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
            .thenReturn(CompletableFuture.completedFuture(null));

        checkoutService.retryPendingRecoveries();

        assertThat(checkout.getFinalizationAttempts()).isEqualTo(1);
        assertThat(checkout.getRecoveryState()).isEqualTo(
            CheckoutRecoveryState.RECONCILIATION_REQUIRED
        );
        assertThat(checkout.getStatus()).isEqualTo(CheckoutStatus.RECONCILIATION_REQUIRED);
        verify(kafkaTemplate).send(
            eq("flashsalex.inventory.finalize-requested"),
            eq(checkoutId.toString()),
            eq("durable-finalization-payload")
        );
    }
}
