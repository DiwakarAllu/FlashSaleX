package com.flashsalex.gateway.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

@RestController
public class GatewayProxyController {

    private static final Map<String, String> HOP_BY_HOP_HEADERS = Map.of(
        "connection", "",
        "content-length", "",
        "host", "",
        "transfer-encoding", "",
        "forwarded", "",
        "x-forwarded-for", "",
        "x-forwarded-host", "",
        "x-forwarded-port", "",
        "x-forwarded-proto", "",
        "x-user-id", ""
    );

    private final RestClient restClient;
    private final Map<String, String> routes;

    public GatewayProxyController(
        RestClient gatewayRestClient,
        @Value("${app.services.user-url}") String userUrl,
        @Value("${app.services.product-url}") String productUrl,
        @Value("${app.services.search-url}") String searchUrl,
        @Value("${app.services.cart-url}") String cartUrl,
        @Value("${app.services.inventory-url}") String inventoryUrl,
        @Value("${app.services.payment-url}") String paymentUrl,
        @Value("${app.services.order-url}") String orderUrl,
        @Value("${app.services.checkout-url}") String checkoutUrl,
        @Value("${app.services.notification-url}") String notificationUrl
    ) {
        this.restClient = gatewayRestClient;
        this.routes = Map.of(
            "/api/v1/notifications", notificationUrl,
            "/api/v1/checkouts", checkoutUrl,
            "/api/v1/payments", paymentUrl,
            "/api/v1/orders", orderUrl,
            "/api/v1/products", productUrl,
            "/api/v1/inventory", inventoryUrl,
            "/api/v1/users", userUrl,
            "/api/v1/cart", cartUrl,
            "/api/v1/search", searchUrl
        );
    }

    @RequestMapping("/**")
    public ResponseEntity<byte[]> proxy(
        HttpServletRequest request,
        @RequestBody(required = false) byte[] body
    ) {
        String path = request.getRequestURI();
        String upstream = routes.entrySet().stream()
            .filter(route -> path.equals(route.getKey()) || path.startsWith(route.getKey() + "/"))
            .map(Map.Entry::getValue)
            .findFirst()
            .orElse(null);
        if (upstream == null) {
            return ResponseEntity.notFound().build();
        }

        HttpMethod method = HttpMethod.valueOf(request.getMethod());
        URI uri = URI.create(stripTrailingSlash(upstream) + path + querySuffix(request));
        return restClient.method(method)
            .uri(uri)
            .headers(headers -> copyRequestHeaders(request, headers))
            .body(body == null ? new byte[0] : body)
            .exchange((outgoingRequest, upstreamResponse) -> {
                HttpHeaders responseHeaders = new HttpHeaders();
                upstreamResponse.getHeaders().forEach((name, values) -> {
                    if (!isHopByHopHeader(name)) {
                        responseHeaders.put(name, values);
                    }
                });
                return ResponseEntity.status(upstreamResponse.getStatusCode())
                    .headers(responseHeaders)
                    .body(upstreamResponse.getBody().readAllBytes());
            });
    }

    private void copyRequestHeaders(HttpServletRequest request, HttpHeaders headers) {
        Enumeration<String> names = request.getHeaderNames();
        while (names != null && names.hasMoreElements()) {
            String name = names.nextElement();
            if (isHopByHopHeader(name)) {
                continue;
            }
            Enumeration<String> values = request.getHeaders(name);
            while (values.hasMoreElements()) {
                headers.add(name, values.nextElement());
            }
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            long userId;
            try {
                userId = Long.parseLong(jwt.getToken().getSubject());
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("JWT subject must be a numeric user ID", exception);
            }
            if (userId <= 0) {
                throw new IllegalArgumentException("JWT subject must be a positive user ID");
            }
            headers.set("X-User-Id", Long.toString(userId));
        }
    }

    private boolean isHopByHopHeader(String name) {
        return HOP_BY_HOP_HEADERS.containsKey(name.toLowerCase(Locale.ROOT));
    }

    private String querySuffix(HttpServletRequest request) {
        String query = request.getQueryString();
        return query == null ? "" : "?" + query;
    }

    private String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
