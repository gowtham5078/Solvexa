package com.veriledger.identity.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class TokenRevocationService {

    private static final Logger log = LoggerFactory.getLogger(TokenRevocationService.class);
    private static final String KEY_PREFIX = "jwt:revoked:";

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final Map<String, Instant> localRevocations = new ConcurrentHashMap<>();

    public TokenRevocationService(ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
    }

    public void revokeToken(String jti, Instant expiresAt) {
        if (jti == null || jti.isBlank() || expiresAt == null) {
            return;
        }
        Duration remaining = Duration.between(Instant.now(), expiresAt);
        if (remaining.isNegative() || remaining.isZero()) {
            return;
        }
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate != null) {
            try {
                redisTemplate.opsForValue().set(KEY_PREFIX + jti, "revoked", remaining);
                return;
            } catch (Exception ex) {
                log.warn("Redis unavailable during token revocation; falling back to local store: {}", ex.getMessage());
            }
        }
        pruneExpiredLocal();
        localRevocations.put(jti, expiresAt);
    }

    public boolean isRevoked(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate != null) {
            try {
                Boolean exists = redisTemplate.hasKey(KEY_PREFIX + jti);
                if (Boolean.TRUE.equals(exists)) {
                    return true;
                }
            } catch (Exception ex) {
                log.warn("Redis unavailable during token revocation check: {}", ex.getMessage());
            }
        }
        Instant expiry = localRevocations.get(jti);
        if (expiry == null) {
            return false;
        }
        if (Instant.now().isAfter(expiry)) {
            localRevocations.remove(jti);
            return false;
        }
        return true;
    }

    private void pruneExpiredLocal() {
        if (localRevocations.size() > 512) {
            Instant now = Instant.now();
            localRevocations.entrySet().removeIf(e -> now.isAfter(e.getValue()));
        }
    }
}
