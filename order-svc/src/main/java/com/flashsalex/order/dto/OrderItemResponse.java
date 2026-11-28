package com.flashsalex.order.dto;

import java.math.BigDecimal;

public record OrderItemResponse(
    String productId,
    int quantity,
    BigDecimal unitPrice,
    BigDecimal subtotal
) {}
