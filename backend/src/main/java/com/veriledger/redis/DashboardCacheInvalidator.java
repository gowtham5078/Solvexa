package com.veriledger.redis;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

@Component
public class DashboardCacheInvalidator {

    private static final Logger log = LoggerFactory.getLogger(DashboardCacheInvalidator.class);

    private final CacheManager cacheManager;

    public DashboardCacheInvalidator(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    public void evictCustomerDashboardAfterCommit(UUID userId) {
        evictAfterCommit(RedisConfig.CACHE_CUSTOMER_DASHBOARD, "dashboard:customer:" + userId);
        evictAdminDashboardAfterCommit();
    }

    public void evictAdminDashboardAfterCommit() {
        evictAfterCommit(
                RedisConfig.CACHE_ADMIN_DASHBOARD,
                "dashboard:admin:summary",
                "dashboard:admin:summary:INR",
                "dashboard:admin:summary:ALL",
                "dashboard:admin:accounts",
                "dashboard:admin:snapshots:ALL",
                "dashboard:admin:snapshots:INR"
        );
    }

    public void evictAuditorDashboardAfterCommit(UUID auditorId) {
        if (auditorId != null) {
            evictAfterCommit(RedisConfig.CACHE_AUDITOR_DASHBOARD, "dashboard:auditor:" + auditorId);
        }
        evictAdminDashboardAfterCommit();
    }

    public void evictPublishedProofsAfterCommit() {
        evictAfterCommit(RedisConfig.CACHE_CUSTOMER_DASHBOARD, "dashboard:customer:published-proofs");
        evictAdminDashboardAfterCommit();
    }

    public void evictAfterCommit(String cacheName, Object... keys) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictNow(cacheName, keys);
                }
            });
        } else {
            evictNow(cacheName, keys);
        }
    }

    private void evictNow(String cacheName, Object... keys) {
        try {
            Cache cache = cacheManager.getCache(cacheName);
            if (cache == null) {
                return;
            }
            for (Object key : keys) {
                if (key != null) {
                    cache.evict(key);
                }
            }
        } catch (RuntimeException ex) {
            log.warn("Failed to evict Redis cache={} after commit (TTL fallback remains bounded): {}",
                    cacheName, ex.getMessage());
        }
    }
}
