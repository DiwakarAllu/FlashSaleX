package com.flashsalex.order.service;

import com.flashsalex.order.dto.CreateOrderItemRequest;
import com.flashsalex.order.dto.CreateOrderRequest;
import com.flashsalex.order.dto.OrderItemResponse;
import com.flashsalex.order.dto.OrderResponse;
import com.flashsalex.order.dto.PaymentResultRequest;
import com.flashsalex.order.entity.CustomerOrder;
import com.flashsalex.order.entity.OrderItem;
import com.flashsalex.order.entity.OrderPaymentStatus;
import com.flashsalex.order.entity.OrderStatus;
import com.flashsalex.order.event.CheckoutEvent;
import com.flashsalex.order.exception.OrderStateException;
import com.flashsalex.order.exception.ResourceNotFoundException;
import com.flashsalex.order.repository.OrderRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderService {

    private static final BigDecimal MAX_ORDER_TOTAL = new BigDecimal("999999999999.99");

    private final OrderRepository orderRepository;

    @Transactional
    public OrderResponse createOrder(Long userId, CreateOrderRequest request) {
        return createOrder(userId, request, null);
    }

    @Transactional
    public OrderResponse createCheckoutOrder(CheckoutEvent event) {
        CustomerOrder existing = orderRepository.findByCheckoutId(event.checkoutId())
            .orElse(null);
        if (existing != null) {
            verifySameCheckout(existing, event);
            return toResponse(existing);
        }
        CreateOrderRequest request = new CreateOrderRequest(
            event.items().stream()
                .map(item -> new CreateOrderItemRequest(
                    item.productId(),
                    item.quantity(),
                    item.unitPrice()
                ))
                .toList(),
            event.currency()
        );
        return createOrder(event.userId(), request, event.checkoutId());
    }

    private OrderResponse createOrder(
        Long userId,
        CreateOrderRequest request,
        java.util.UUID checkoutId
    ) {
        CustomerOrder order = new CustomerOrder(userId, request.currency(), checkoutId);
        Set<String> productIds = new HashSet<>();

        for (CreateOrderItemRequest item : request.items()) {
            String productId = item.productId().trim();
            if (!productIds.add(productId)) {
                throw new IllegalArgumentException("Duplicate product ID: " + productId);
            }
            order.addItem(productId, item.quantity(), item.unitPrice());
        }

        if (order.getTotalAmount().compareTo(MAX_ORDER_TOTAL) > 0) {
            throw new IllegalArgumentException("Order total exceeds the supported amount");
        }

        return toResponse(orderRepository.save(order));
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(Long userId, UUID orderId) {
        CustomerOrder order = orderRepository.findByOrderIdAndUserId(orderId, userId)
            .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        return toResponse(order);
    }

    @Transactional
    public OrderResponse applyPaymentResult(
        Long userId,
        UUID orderId,
        PaymentResultRequest request
    ) {
        CustomerOrder order = orderRepository.findByOrderIdAndUserIdForUpdate(orderId, userId)
            .orElseThrow(() -> new ResourceNotFoundException("Order not found"));

        OrderStatus targetStatus = request.status() == OrderPaymentStatus.SUCCEEDED
            ? OrderStatus.PLACED
            : OrderStatus.PAYMENT_FAILED;

        if (order.getStatus() == targetStatus && request.paymentId().equals(order.getPaymentId())) {
            return toResponse(order);
        }

        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new OrderStateException("Payment result has already been recorded for this order");
        }

        order.applyPayment(request.paymentId(), request.status());
        return toResponse(order);
    }

    @Transactional
    public OrderResponse applyCheckoutPayment(CheckoutEvent event) {
        if (event.orderId() == null || event.paymentId() == null
            || event.paymentStatus() == null || event.userId() == null) {
            throw new IllegalArgumentException("Payment event is missing required order details");
        }
        CustomerOrder order = orderRepository.findByCheckoutIdForUpdate(event.checkoutId())
            .orElseThrow(() -> new ResourceNotFoundException("Order not found for checkout"));
        if (!order.getOrderId().equals(event.orderId())
            || !order.getUserId().equals(event.userId())) {
            throw new OrderStateException("Payment event does not match the checkout order");
        }
        if ("REFUNDED".equals(event.paymentStatus())) {
            if (order.getStatus() == OrderStatus.REFUNDED
                && event.paymentId().equals(order.getPaymentId())) {
                return toResponse(order);
            }
            if (order.getStatus() != OrderStatus.PLACED
                || !event.paymentId().equals(order.getPaymentId())) {
                throw new OrderStateException(
                    "Refund event does not match a successfully paid order"
                );
            }
            order.refundPayment();
            return toResponse(order);
        }
        OrderPaymentStatus status = OrderPaymentStatus.valueOf(event.paymentStatus());
        OrderStatus targetStatus = status == OrderPaymentStatus.SUCCEEDED
            ? OrderStatus.PLACED
            : OrderStatus.PAYMENT_FAILED;
        if (order.getStatus() == targetStatus && event.paymentId().equals(order.getPaymentId())) {
            return toResponse(order);
        }
        if (order.getStatus() == OrderStatus.REFUNDED
            && "SUCCEEDED".equals(event.paymentStatus())
            && event.paymentId().equals(order.getPaymentId())) {
            return toResponse(order);
        }

        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new OrderStateException("Payment result has already been recorded for this order");
        }
        order.applyPayment(event.paymentId(), status);
        return toResponse(order);
    }

    private void verifySameCheckout(CustomerOrder order, CheckoutEvent event) {
        if (!order.getUserId().equals(event.userId())
            || !order.getCurrency().equals(event.currency())) {
            throw new OrderStateException("Checkout ID was reused with different order details");
        }
        Map<String, CheckoutEvent.Item> requestedItems = new HashMap<>();
        for (CheckoutEvent.Item item : event.items()) {
            if (requestedItems.put(item.productId(), item) != null) {
                throw new OrderStateException("Checkout contains duplicate product IDs");
            }
        }
        if (requestedItems.size() != order.getItems().size()) {
            throw new OrderStateException("Checkout ID was reused with different order items");
        }
        for (OrderItem item : order.getItems()) {
            CheckoutEvent.Item requested = requestedItems.get(item.getProductId());
            if (requested == null || requested.quantity() != item.getQuantity()
                || requested.unitPrice().compareTo(item.getUnitPrice()) != 0) {
                throw new OrderStateException("Checkout ID was reused with different order items");
            }
        }
    }

    private OrderResponse toResponse(CustomerOrder order) {
        List<OrderItemResponse> items = order.getItems().stream()
            .map(this::toItemResponse)
            .toList();

        return new OrderResponse(
            order.getOrderId(),
            order.getUserId(),
            items,
            order.getTotalAmount(),
            order.getCurrency(),
            order.getPaymentId(),
            order.getStatus(),
            order.getCreatedAt(),
            order.getUpdatedAt()
        );
    }

    private OrderItemResponse toItemResponse(OrderItem item) {
        return new OrderItemResponse(
            item.getProductId(),
            item.getQuantity(),
            item.getUnitPrice(),
            item.getSubtotal()
        );
    }
}
