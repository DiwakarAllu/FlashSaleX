package com.flashsalex.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.flashsalex.payment.dto.MockPaymentOutcome;
import com.flashsalex.payment.dto.PaymentRequest;
import com.flashsalex.payment.entity.PaymentStatus;
import com.flashsalex.payment.exception.IdempotencyConflictException;
import com.flashsalex.payment.exception.ResourceNotFoundException;
import com.flashsalex.payment.repository.PaymentRepository;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class PaymentServiceIntegrationTest {

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentRepository paymentRepository;

    @BeforeEach
    void clearPayments() {
        paymentRepository.deleteAll();
    }

    @Test
    void approvedPaymentIsPersistedAndIdempotent() {
        Long userId = 1001L;
        PaymentRequest request = request(MockPaymentOutcome.APPROVE);

        var first = paymentService.processPayment(userId, "order-payment-1", request);
        var retry = paymentService.processPayment(userId, "order-payment-1", request);

        assertThat(first.paymentId()).isEqualTo(retry.paymentId());
        assertThat(first.status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(paymentRepository.count()).isEqualTo(1);
    }

    @Test
    void declinedPaymentIsPersisted() {
        var payment = paymentService.processPayment(
            1001L,
            "order-payment-2",
            request(MockPaymentOutcome.DECLINE)
        );

        assertThat(payment.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(paymentRepository.count()).isEqualTo(1);
    }

    @Test
    void idempotencyKeyCannotBeReusedWithDifferentRequest() {
        paymentService.processPayment(
            1001L,
            "order-payment-3",
            request(MockPaymentOutcome.APPROVE)
        );

        assertThatThrownBy(() -> paymentService.processPayment(
            1001L,
            "order-payment-3",
            new PaymentRequest(
                UUID.randomUUID(),
                new BigDecimal("19.99"),
                "USD",
                MockPaymentOutcome.APPROVE
            )
        )).isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void paymentIsOnlyReadableByItsUser() {
        var payment = paymentService.processPayment(
            1001L,
            "order-payment-4",
            request(MockPaymentOutcome.APPROVE)
        );

        assertThatThrownBy(() -> paymentService.getPayment(1002L, payment.paymentId()))
            .isInstanceOf(ResourceNotFoundException.class);
    }

    private PaymentRequest request(MockPaymentOutcome outcome) {
        return new PaymentRequest(
            UUID.randomUUID(),
            new BigDecimal("19.99"),
            "USD",
            outcome
        );
    }
}
