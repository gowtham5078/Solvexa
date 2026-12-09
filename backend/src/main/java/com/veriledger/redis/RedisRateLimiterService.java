package com.veriledger.redis;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class RedisRateLimiterService {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiterService.class);
    private static final int MAX_LOCAL_BUCKETS = 10_000;

    private static final DefaultRedisScript<List> ATOMIC_RATE_LIMIT_SCRIPT;

    static {
        ATOMIC_RATE_LIMIT_SCRIPT = new DefaultRedisScript<>();
        ATOMIC_RATE_LIMIT_SCRIPT.setScriptText(
                """
                local current = redis.call('INCR', KEYS[1])
                if current == 1 then
                  redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1]))
                end
                local ttl = redis.call('TTL', KEYS[1])
                if ttl < 0 then
                  redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1]))
                  ttl = tonumber(ARGV[1])
                end
                return {current, ttl}
                """
        );
        ATOMIC_RATE_LIMIT_SCRIPT.setResultType(List.class);
    }

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final RateLimitProperties properties;
    private final ConcurrentHashMap<String, LocalWindowBucket> localFallbackBuckets = new ConcurrentHashMap<>();

    public RedisRateLimiterService(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            RateLimitProperties properties) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.properties = properties;
    }

    public RateLimitDecision checkLimit(String scope, String clientIdentifier, int maxRequests, long windowSeconds) {
        int effectiveLimit = Math.max(1, maxRequests);
        long effectiveWindow = Math.max(1L, windowSeconds);
        if (!properties.isEnabled()) {
            return RateLimitDecision.pass(effectiveLimit);
        }

        String sanitizedId = (clientIdentifier == null || clientIdentifier.isBlank()) ? "unknown" : clientIdentifier.trim();
        String key = "rate-limit:" + scope + ":" + sanitizedId;

        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate == null) {
            return checkLocalFallback(key, effectiveLimit, effectiveWindow);
        }

        try {
            List<?> result = redisTemplate.execute(
                    ATOMIC_RATE_LIMIT_SCRIPT,
                    Collections.singletonList(key),
                    String.valueOf(effectiveWindow)
            );
            if (result == null || result.size() < 2) {
                return checkLocalFallback(key, effectiveLimit, effectiveWindow);
            }
            long current = ((Number) result.get(0)).longValue();
            long ttl = Math.max(1L, ((Number) result.get(1)).longValue());
            boolean allowed = current <= effectiveLimit;
            long remaining = Math.max(0L, effectiveLimit - current);
            return new RateLimitDecision(allowed, effectiveLimit, remaining, allowed ? 0L : ttl);
        } catch (Exception ex) {
            log.warn("Redis unavailable for rate limiting on scope={}; enforcing bounded in-memory fallback: {}",
                    scope, ex.getMessage());
            return checkLocalFallback(key, effectiveLimit, effectiveWindow);
        }
    }

    private RateLimitDecision checkLocalFallback(String key, int limit, long windowSeconds) {
        long nowSec = Instant.now().getEpochSecond();
        if (localFallbackBuckets.size() >= MAX_LOCAL_BUCKETS) {
            localFallbackBuckets.entrySet().removeIf(e -> e.getValue().expiresAtEpochSec() <= nowSec);
            if (localFallbackBuckets.size() >= MAX_LOCAL_BUCKETS) {
                localFallbackBuckets.clear();
            }
        }
        LocalWindowBucket bucket = localFallbackBuckets.compute(key, (k, existing) -> {
            if (existing == null || existing.expiresAtEpochSec() <= nowSec) {
                return new LocalWindowBucket(nowSec + windowSeconds, new AtomicInteger(1));
            }
            existing.counter().incrementAndGet();
            return existing;
        });
        int current = bucket.counter().get();
        long ttl = Math.max(1L, bucket.expiresAtEpochSec() - nowSec);
        boolean allowed = current <= limit;
        long remaining = Math.max(0L, limit - current);
        return new RateLimitDecision(allowed, limit, remaining, allowed ? 0L : ttl);
    }

    private record LocalWindowBucket(long expiresAtEpochSec, AtomicInteger counter) {
    }

    public record RateLimitDecision(
            boolean allowed,
            long limit,
            long remaining,
            long retryAfterSeconds
    ) {
        public static RateLimitDecision pass(long limit) {
            return new RateLimitDecision(true, limit, limit, 0L);
        }
    }
}
