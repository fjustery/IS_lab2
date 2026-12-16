package com.p3319.lab2.service;

import java.util.concurrent.atomic.AtomicBoolean;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.p3319.lab2.dto.cache.CacheStatsResponse;

import jakarta.persistence.EntityManagerFactory;

/**
 * Manages the runtime toggle and Hibernate statistics snapshot for L2 JPA cache logging.
 */
@Service
public class CacheStatsLoggingService {

    private final AtomicBoolean loggingEnabled;
    private final EntityManagerFactory entityManagerFactory;

    public CacheStatsLoggingService(
            @Value("${app.cache.stats-logging.enabled:true}") boolean initialEnabled,
            EntityManagerFactory entityManagerFactory) {
        this.loggingEnabled = new AtomicBoolean(initialEnabled);
        this.entityManagerFactory = entityManagerFactory;
    }

    public boolean isEnabled() {
        return loggingEnabled.get();
    }

    public boolean setEnabled(boolean enabled) {
        loggingEnabled.set(enabled);
        return enabled;
    }

    public Statistics getStatistics() {
        return entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    public CacheStatsResponse getStatsSnapshot() {
        Statistics stats = getStatistics();
        long hits = stats.getSecondLevelCacheHitCount();
        long misses = stats.getSecondLevelCacheMissCount();
        long total = hits + misses;
        double hitRatio = total > 0 ? (double) hits / total : 0.0;

        return new CacheStatsResponse(
                loggingEnabled.get(),
                hits,
                misses,
                stats.getSecondLevelCachePutCount(),
                stats.getQueryCacheHitCount(),
                stats.getQueryCacheMissCount(),
                stats.getQueryCachePutCount(),
                hitRatio
        );
    }
}
