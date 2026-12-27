package com.flashsalex.notification.service;

import com.flashsalex.notification.dto.NotificationResponse;
import com.flashsalex.notification.entity.Notification;
import com.flashsalex.notification.event.OrderEvent;
import com.flashsalex.notification.repository.NotificationRepository;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class NotificationService {

    private static final String ORDER_CREATED = "ORDER_CREATED";
    private static final String ORDER_PAYMENT_RECORDED = "ORDER_PAYMENT_RECORDED";

    private final NotificationRepository notificationRepository;

    public NotificationService(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    @Transactional
    public void recordOrderCreated(OrderEvent event) {
        saveIfNew(
            event,
            ORDER_CREATED,
            "Order received",
            "Order " + event.orderId() + " has been created and is awaiting payment confirmation."
        );
    }

    @Transactional
    public void recordPaymentResult(OrderEvent event) {
        if ("REFUNDED".equals(event.paymentStatus())) {
            saveIfNew(
                event,
                "ORDER_PAYMENT_REFUNDED",
                "Payment refunded",
                "Payment for order " + event.orderId() + " was refunded."
            );
            return;
        }
        boolean succeeded = "SUCCEEDED".equals(event.paymentStatus());
        String title = succeeded ? "Payment confirmed" : "Payment failed";
        String message = succeeded
            ? "Payment for order " + event.orderId() + " was confirmed."
            : "Payment for order " + event.orderId() + " was declined. The order was not completed.";
        saveIfNew(event, ORDER_PAYMENT_RECORDED, title, message);
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> getNotifications(Long userId) {
        return notificationRepository.findTop100ByUserIdOrderByCreatedAtDesc(userId).stream()
            .map(this::response)
            .toList();
    }

    @Transactional
    public NotificationResponse markRead(Long userId, Long notificationId) {
        Notification notification = notificationRepository.findByIdAndUserId(notificationId, userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        notification.markRead();
        return response(notificationRepository.save(notification));
    }

    private void saveIfNew(OrderEvent event, String eventType, String title, String message) {
        validate(event);
        if (notificationRepository.existsByCheckoutIdAndEventType(event.checkoutId(), eventType)) {
            return;
        }
        notificationRepository.save(new Notification(
            event.checkoutId(),
            event.orderId(),
            event.userId(),
            eventType,
            title,
            message
        ));
    }

    private void validate(OrderEvent event) {
        if (event.checkoutId() == null || event.orderId() == null
            || event.userId() == null || event.userId() <= 0) {
            throw new IllegalArgumentException("Order event is missing its checkout, order, or user ID");
        }
    }

    private NotificationResponse response(Notification notification) {
        return new NotificationResponse(
            notification.getId(),
            notification.getCheckoutId(),
            notification.getOrderId(),
            notification.getEventType(),
            notification.getTitle(),
            notification.getMessage(),
            notification.getCreatedAt(),
            notification.getReadAt()
        );
    }
}
