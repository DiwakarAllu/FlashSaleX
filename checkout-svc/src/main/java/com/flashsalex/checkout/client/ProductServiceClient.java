package com.flashsalex.checkout.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Component
public class ProductServiceClient {

    private final RestClient restClient;

    public ProductServiceClient(@Value("${app.services.product-url}") String baseUrl) {
        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
    }

    public Product getProduct(String productId) {
        try {
            Product product = restClient.get()
                .uri("/api/v1/products/{productId}", productId)
                .retrieve()
                .body(Product.class);
            if (product == null || product.price() == null || product.price().signum() <= 0
                || product.price().stripTrailingZeros().scale() > 2
                || product.currency() == null
                || !product.currency().matches("^[A-Z]{3}$")
                || !product.active()) {
                throw new CheckoutDependencyException("Invalid product response");
            }
            return product;
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                throw new CartServiceClient.CheckoutInputException(
                    "Product is unavailable: " + productId
                );
            }
            throw new CheckoutDependencyException("Product Service returned an error");
        } catch (ResourceAccessException ex) {
            throw new CheckoutDependencyException("Product Service is unavailable");
        }
    }

    public record Product(
        @JsonAlias({"id", "productId"}) String productId,
        @JsonAlias({"title", "name"}) String name,
        BigDecimal price,
        String currency,
        boolean active
    ) {}

    public static class CheckoutDependencyException extends RuntimeException {
        public CheckoutDependencyException(String message) {
            super(message);
        }
    }
}
