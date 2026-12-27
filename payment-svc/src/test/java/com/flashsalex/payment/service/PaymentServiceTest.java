package com.flashsalex.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.flashsalex.payment.dto.MockPaymentOutcome;
import com.flashsalex.payment.entity.Payment;
import com.flashsalex.payment.entity.PaymentStatus;
import com.flashsalex.payment.repository.PaymentRepository;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class PaymentServiceTest {

    @Test
    void repeatedCheckoutRefundsAreIdempotentWithoutExternalPaymentProvider() {
        PaymentRepository repository = mock(PaymentRepository.class);
        PaymentService service = new PaymentService(repository);
        ReflectionTestUtils.setField(service, "mockMode", true);
        UUID checkoutId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        Payment payment = new Payment(
            orderId,
            1001L,
            new BigDecimal("19.99"),
            "USD",
            "checkout-" + checkoutId + "-payment",
            MockPaymentOutcome.APPROVE
        );
        when(repository.findByPaymentIdAndUserIdForUpdate(paymentId, 1001L))
            .thenReturn(Optional.of(payment));

        var first = service.refundCheckoutPayment(1001L, checkoutId, orderId, paymentId);
        var retry = service.refundCheckoutPayment(1001L, checkoutId, orderId, paymentId);

        assertThat(first.status()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(retry.status()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
    }
}
