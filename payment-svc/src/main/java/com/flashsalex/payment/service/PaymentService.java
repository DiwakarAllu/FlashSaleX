package com.flashsalex.payment.service;

import com.flashsalex.payment.dto.PaymentRequest;
import com.flashsalex.payment.dto.PaymentResponse;
import com.flashsalex.payment.entity.Payment;
import com.flashsalex.payment.exception.IdempotencyConflictException;
import com.flashsalex.payment.exception.PaymentServiceUnavailableException;
import com.flashsalex.payment.exception.ResourceNotFoundException;
import com.flashsalex.payment.repository.PaymentRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;

    @Value("${app.payment.mock-mode:true}")
    private boolean mockMode;

    @Transactional
    public PaymentResponse processPayment(
        Long userId,
        String idempotencyKey,
        PaymentRequest request
    ) {
        Payment existing = paymentRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (existing != null) {
            verifySameRequest(existing, userId, request);
            return toResponse(existing);
        }

        if (!mockMode) {
            throw new PaymentServiceUnavailableException(
                "No real payment provider is configured"
            );
        }

        Payment payment = new Payment(
            request.orderId(),
            userId,
            request.amount(),
            request.currency(),
            idempotencyKey,
            request.mockOutcome()
        );

        try {
            return toResponse(paymentRepository.saveAndFlush(payment));
        } catch (DataIntegrityViolationException ex) {
            throw new IdempotencyConflictException(
                "Idempotency key has already been used"
            );
        }
    }

    @Transactional
    public PaymentResponse refundCheckoutPayment(
        Long userId,
        UUID checkoutId,
        UUID orderId,
        UUID paymentId
    ) {
        if (!mockMode) {
            throw new PaymentServiceUnavailableException(
                "No real payment provider is configured for refunds"
            );
        }
        Payment payment = paymentRepository
            .findByPaymentIdAndUserIdForUpdate(paymentId, userId)
            .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        String expectedIdempotencyKey = "checkout-" + checkoutId + "-payment";
        if (!payment.getOrderId().equals(orderId)
            || !payment.getIdempotencyKey().equals(expectedIdempotencyKey)) {
            throw new IdempotencyConflictException(
                "Refund request does not match the recorded checkout payment"
            );
        }
        payment.refund();
        return toResponse(payment);
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPayment(Long userId, UUID paymentId) {
        Payment payment = paymentRepository.findByPaymentIdAndUserId(paymentId, userId)
            .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        return toResponse(payment);
    }

    private void verifySameRequest(Payment existing, Long userId, PaymentRequest request) {
        if (!existing.getUserId().equals(userId)
            || !existing.getOrderId().equals(request.orderId())
            || existing.getAmount().compareTo(request.amount()) != 0
            || !existing.getCurrency().equals(request.currency())
            || existing.getMockOutcome() != request.mockOutcome()) {
            throw new IdempotencyConflictException(
                "Idempotency key was already used with different payment details"
            );
        }
    }

    private PaymentResponse toResponse(Payment payment) {
        return new PaymentResponse(
            payment.getPaymentId(),
            payment.getOrderId(),
            payment.getAmount(),
            payment.getCurrency(),
            payment.getStatus(),
            payment.getCreatedAt()
        );
    }
}
