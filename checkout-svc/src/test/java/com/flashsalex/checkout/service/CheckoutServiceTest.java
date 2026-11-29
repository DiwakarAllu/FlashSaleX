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
import com.flashsalex.checkout.event.CheckoutEvent;
import com.flashsalex.checkout.repository.CheckoutRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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

        assertThat(result.status()).isEqualTo(com.flashsalex.checkout.entity.CheckoutStatus.COMPLETED);
        assertThat(result.orderId()).isEqualTo(orderId);
        assertThat(result.paymentId()).isEqualTo(paymentId);
        verify(cartServiceClient).clearCart(1001L);
    }
}
