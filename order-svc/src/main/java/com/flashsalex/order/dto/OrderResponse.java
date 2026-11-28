package com.flashsalex.order.dto;

import com.flashsalex.order.entity.OrderStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
    UUID orderId,
    Long userId,
    List<OrderItemResponse> items,
    BigDecimal totalAmount,
    String currency,
    UUID paymentId,
    OrderStatus status,
    LocalDateTime createdAt,
    LocalDateTime updatedAt
) {}
