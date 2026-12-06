package com.flashsalex.gateway;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

@SpringBootTest(properties = {
    "app.jwt.secret=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
    "app.jwt.issuer=test-issuer",
    "app.gateway.rate-limit.capacity=100",
    "app.gateway.rate-limit.refill-tokens-per-second=1"
})
@AutoConfigureMockMvc
class GatewayRoutingIntegrationTest {

    private static final HttpServer UPSTREAM = startUpstream();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtEncoder jwtEncoder;

    @AfterAll
    static void stopUpstream() {
        UPSTREAM.stop(0);
    }

    @DynamicPropertySource
    static void upstreamProperties(DynamicPropertyRegistry registry) {
        registry.add(
            "app.services.user-url",
            () -> "http://localhost:" + UPSTREAM.getAddress().getPort()
        );
        registry.add(
            "app.services.cart-url",
            () -> "http://localhost:" + UPSTREAM.getAddress().getPort()
        );
        registry.add(
            "app.services.product-url",
            () -> "http://localhost:" + UPSTREAM.getAddress().getPort()
        );
        registry.add(
            "app.services.search-url",
            () -> "http://localhost:" + UPSTREAM.getAddress().getPort()
        );
    }

    @Test
    void protectedRouteRequiresTokenAndForwardsVerifiedUserIdentity() throws Exception {
        mockMvc.perform(get("/api/v1/cart").header("X-User-Id", "999"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/cart")
                .header("Authorization", "Bearer " + tokenFor("42"))
                .header("X-User-Id", "999"))
            .andExpect(status().isOk())
            .andExpect(content().string("user=42"));
    }

    @Test
    void publicProductRouteForwardsWithoutTrustingClientIdentityHeader() throws Exception {
        mockMvc.perform(get("/api/v1/products/search?q=flash")
                .header("X-User-Id", "999"))
            .andExpect(status().isOk())
            .andExpect(content().string("user=missing"));
    }

    @Test
    void publicUserSignupRouteUsesVersionedPrefix() throws Exception {
        mockMvc.perform(post("/api/v1/users/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(content().string("user=missing"));
    }

    @Test
    void publicSearchRouteUsesVersionedPrefix() throws Exception {
        mockMvc.perform(get("/api/v1/search?q=flash"))
            .andExpect(status().isOk())
            .andExpect(content().string("user=missing"));
    }

    private String tokenFor(String subject) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer("test-issuer")
            .subject(subject)
            .issuedAt(now)
            .expiresAt(now.plusSeconds(300))
            .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(
            JwsHeader.with(MacAlgorithm.HS256).build(),
            claims
        )).getTokenValue();
    }

    private static HttpServer startUpstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", exchange -> {
                String userId = exchange.getRequestHeaders().getFirst("X-User-Id");
                byte[] response = ("user=" + (userId == null ? "missing" : userId))
                    .getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
