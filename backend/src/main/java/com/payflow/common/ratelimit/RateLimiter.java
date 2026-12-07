package com.payflow.common.ratelimit;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory token buckets keyed by client (IP address, user or API key). Limits apply per instance; put a
 * shared limiter (API gateway, load balancer) in front when running many instances.
 */
@Component
public class RateLimiter {

    private static final int MAX_TRACKED_KEYS = 200_000;
    private static final long IDLE_EVICTION_MILLIS = 10 * 60 * 1000L;

    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final Clock clock;

    public RateLimiter(Clock clock) {
        this.clock = clock;
    }

    public Decision tryConsume(String key, int perMinute) {
        if (buckets.size() > MAX_TRACKED_KEYS) {
            evictIdle();
        }
        long now = clock.millis();
        Bucket bucket = buckets.computeIfAbsent(key, k -> new Bucket(perMinute, now));
        return bucket.tryConsume(perMinute, now);
    }

    @Scheduled(fixedDelay = 60_000)
    public void evictIdle() {
        long cutoff = clock.millis() - IDLE_EVICTION_MILLIS;
        buckets.entrySet().removeIf(e -> e.getValue().lastSeen < cutoff);
    }

    public record Decision(boolean allowed, int limit, int remaining, long retryAfterSeconds) {
    }

    private static final class Bucket {
        private double tokens;
        private long lastRefill;
        private volatile long lastSeen;

        Bucket(int capacity, long now) {
            this.tokens = capacity;
            this.lastRefill = now;
            this.lastSeen = now;
        }

        synchronized Decision tryConsume(int capacity, long now) {
            double refillPerMilli = capacity / 60_000.0;
            tokens = Math.min(capacity, tokens + (now - lastRefill) * refillPerMilli);
            lastRefill = now;
            lastSeen = now;
            if (tokens >= 1) {
                tokens -= 1;
                return new Decision(true, capacity, (int) tokens, 0);
            }
            long retryAfter = (long) Math.ceil((1 - tokens) / refillPerMilli / 1000.0);
            return new Decision(false, capacity, 0, Math.max(1, retryAfter));
        }
    }
}
