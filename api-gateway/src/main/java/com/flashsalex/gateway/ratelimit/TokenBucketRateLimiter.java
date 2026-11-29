package com.flashsalex.gateway.ratelimit;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class TokenBucketRateLimiter {

    private static final long IDLE_BUCKET_TTL_NANOS = 10 * 60 * 1_000_000_000L;

    private final int capacity;
    private final double refillTokensPerSecond;
    private final ConcurrentMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public TokenBucketRateLimiter(
        @Value("${app.gateway.rate-limit.capacity:120}") int capacity,
        @Value("${app.gateway.rate-limit.refill-tokens-per-second:2}") double refillTokensPerSecond
    ) {
        if (capacity < 1 || refillTokensPerSecond <= 0) {
            throw new IllegalArgumentException("Rate limit capacity and refill rate must be positive");
        }
        this.capacity = capacity;
        this.refillTokensPerSecond = refillTokensPerSecond;
    }

    public boolean tryAcquire(String key) {
        long now = System.nanoTime();
        return buckets.computeIfAbsent(key, ignored -> new Bucket(capacity, now))
            .tryAcquire(now, capacity, refillTokensPerSecond);
    }

    @Scheduled(fixedDelayString = "${app.gateway.rate-limit.cleanup-ms:60000}")
    public void removeIdleBuckets() {
        long cutoff = System.nanoTime() - IDLE_BUCKET_TTL_NANOS;
        buckets.entrySet().removeIf(entry -> entry.getValue().lastUsedNanos() < cutoff);
    }

    private static final class Bucket {
        private double tokens;
        private long lastRefillNanos;
        private volatile long lastUsedNanos;

        private Bucket(int capacity, long now) {
            this.tokens = capacity;
            this.lastRefillNanos = now;
            this.lastUsedNanos = now;
        }

        private synchronized boolean tryAcquire(
            long now,
            int capacity,
            double refillTokensPerSecond
        ) {
            long elapsed = Math.max(0, now - lastRefillNanos);
            tokens = Math.min(capacity, tokens + elapsed * refillTokensPerSecond / 1_000_000_000d);
            lastRefillNanos = now;
            lastUsedNanos = now;
            if (tokens < 1) {
                return false;
            }
            tokens -= 1;
            return true;
        }

        private long lastUsedNanos() {
            return lastUsedNanos;
        }
    }
}
