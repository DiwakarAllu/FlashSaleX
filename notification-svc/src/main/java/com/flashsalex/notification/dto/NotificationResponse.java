package com.flashsalex.notification.dto;

import java.time.Instant;
import java.util.UUID;

public record NotificationResponse(
    Long id,
    UUID checkoutId,
    UUID orderId,
    String eventType,
    String title,
    String message,
    Instant createdAt,
    Instant readAt
) {}
