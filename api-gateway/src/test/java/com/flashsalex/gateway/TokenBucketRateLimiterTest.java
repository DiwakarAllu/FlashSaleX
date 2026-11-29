package com.flashsalex.gateway;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.flashsalex.gateway.ratelimit.TokenBucketRateLimiter;
import org.junit.jupiter.api.Test;

class TokenBucketRateLimiterTest {

    @Test
    void limitsEachIdentityIndependently() {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(2, 0.001);

        assertTrue(limiter.tryAcquire("user:1"));
        assertTrue(limiter.tryAcquire("user:1"));
        assertFalse(limiter.tryAcquire("user:1"));
        assertTrue(limiter.tryAcquire("user:2"));
    }
}
