package com.flashsalex.notification.event;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import com.flashsalex.notification.repository.NotificationRepository;

@SpringBootTest(properties = {
    "app.jwt.secret=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
    "app.jwt.issuer=test-issuer",
    "spring.datasource.url=jdbc:h2:mem:notifications;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.kafka.listener.auto-startup=true"
})
@EmbeddedKafka(partitions = 1, topics = {
    "flashsalex.order.created",
    "flashsalex.order.payment-recorded"
})
@DirtiesContext
class OrderNotificationKafkaIntegrationTest {

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private NotificationRepository notificationRepository;

    @Test
    void consumesOrderEventsAndDeduplicatesRedelivery() throws Exception {
        String checkoutId = "44a03211-0931-4d8c-92f5-83c81489db68";
        String orderId = "3f0b5faa-93d6-4ea6-9a7f-d8d46bc4cd55";
        String declinedCheckoutId = "b56cb984-3aed-4bfc-a702-cfed450d6014";
        String declinedOrderId = "7f2a3691-d8fd-4efb-922a-4a2edc3cb642";
        String refundedCheckoutId = "f06d3a6e-0913-47e1-a17c-90db9a64a1f2";
        String refundedOrderId = "2bf2517c-ec44-49ba-88de-275a5214fc06";
        String orderCreated = """
            {"eventType":"ORDER_CREATED","checkoutId":"%s","userId":42,
             "currency":"USD","orderId":"%s","amount":25.00}
            """.formatted(checkoutId, orderId);
        String paymentRecorded = """
            {"eventType":"ORDER_PAYMENT_RECORDED","checkoutId":"%s","userId":42,
             "currency":"USD","orderId":"%s","paymentStatus":"SUCCEEDED"}
            """.formatted(checkoutId, orderId);
        String paymentFailed = """
            {"eventType":"ORDER_PAYMENT_RECORDED","checkoutId":"%s","userId":42,
             "currency":"USD","orderId":"%s","paymentStatus":"FAILED"}
            """.formatted(declinedCheckoutId, declinedOrderId);
        String paymentRefunded = """
            {"eventType":"ORDER_PAYMENT_RECORDED","checkoutId":"%s","userId":42,
             "currency":"USD","orderId":"%s","paymentStatus":"REFUNDED"}
            """.formatted(refundedCheckoutId, refundedOrderId);

        kafkaTemplate.send("flashsalex.order.created", checkoutId, orderCreated).get();
        kafkaTemplate.send("flashsalex.order.created", checkoutId, orderCreated).get();
        kafkaTemplate.send("flashsalex.order.payment-recorded", checkoutId, paymentRecorded).get();
        kafkaTemplate.send(
            "flashsalex.order.payment-recorded",
            declinedCheckoutId,
            paymentFailed
        ).get();
        kafkaTemplate.send(
            "flashsalex.order.payment-recorded",
            refundedCheckoutId,
            paymentRefunded
        ).get();
        kafkaTemplate.send(
            "flashsalex.order.payment-recorded",
            refundedCheckoutId,
            paymentRefunded
        ).get();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
            assertEquals(4, notificationRepository.count())
        );
        var notifications = notificationRepository.findTop100ByUserIdOrderByCreatedAtDesc(42L);
        assertEquals(1, notifications.stream()
            .filter(notification -> "ORDER_CREATED".equals(notification.getEventType()))
            .count());
        assertEquals("Payment confirmed", notifications.stream()
            .filter(notification -> checkoutId.equals(notification.getCheckoutId().toString()))
            .filter(notification -> "ORDER_PAYMENT_RECORDED".equals(notification.getEventType()))
            .findFirst()
            .orElseThrow()
            .getTitle());
        assertEquals("Payment failed", notifications.stream()
            .filter(notification -> declinedCheckoutId.equals(notification.getCheckoutId().toString()))
            .findFirst()
            .orElseThrow()
            .getTitle());
        assertEquals("Payment refunded", notifications.stream()
            .filter(notification -> refundedCheckoutId.equals(notification.getCheckoutId().toString()))
            .findFirst()
            .orElseThrow()
            .getTitle());
    }
}
