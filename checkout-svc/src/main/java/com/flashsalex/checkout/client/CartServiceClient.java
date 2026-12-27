package com.flashsalex.checkout.client;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;

@Component
public class CartServiceClient {

    private final RestClient restClient;

    public CartServiceClient(@Value("${app.services.cart-url}") String baseUrl) {
        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
    }

    public Cart getCart(Long userId) {
        try {
            Cart cart = restClient.get()
                .uri("/api/v1/cart")
                .header("X-User-Id", userId.toString())
                .retrieve()
                .body(Cart.class);
            if (cart == null || cart.items() == null || cart.items().isEmpty()) {
                throw new CheckoutInputException("Cart is empty");
            }
            return cart;
        } catch (RestClientResponseException ex) {
            throw new CheckoutDependencyException("Cart Service returned an error");
        } catch (ResourceAccessException ex) {
            throw new CheckoutDependencyException("Cart Service is unavailable");
        }
    }

    public void clearCart(Long userId) {
        try {
            restClient.delete()
                .uri("/api/v1/cart")
                .header("X-User-Id", userId.toString())
                .retrieve()
                .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            throw new CheckoutDependencyException("Cart Service returned an error");
        } catch (ResourceAccessException ex) {
            throw new CheckoutDependencyException("Cart Service is unavailable");
        }
    }

    public record Cart(List<CartItem> items) {}

    public record CartItem(String productId, Integer quantity) {}

    public static class CheckoutInputException extends RuntimeException {
        public CheckoutInputException(String message) {
            super(message);
        }
    }

    public static class CheckoutDependencyException extends RuntimeException {
        public CheckoutDependencyException(String message) {
            super(message);
        }
    }
}
