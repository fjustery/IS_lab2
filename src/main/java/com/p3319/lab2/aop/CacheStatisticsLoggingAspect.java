package com.p3319.lab2.aop;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.hibernate.stat.Statistics;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import com.p3319.lab2.service.CacheStatsLoggingService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Logs Hibernate L2 and Query Cache hit/miss/put deltas around service calls when enabled.
 * Ordered before @Transactional so post-commit L2 puts are captured in the delta.
 */
@Slf4j
@Aspect
@Component
@Order(1)
@RequiredArgsConstructor
public class CacheStatisticsLoggingAspect {

    private final CacheStatsLoggingService cacheStatsLoggingService;

    @Around("execution(* com.p3319.lab2.service.*.*(..)) "
            + "&& !within(com.p3319.lab2.service.CacheStatsLoggingService) "
            + "&& !within(com.p3319.lab2.service.NotificationService)")
    public Object logCacheStatistics(ProceedingJoinPoint joinPoint) throws Throwable {
        if (!cacheStatsLoggingService.isEnabled()) {
            return joinPoint.proceed();
        }

        Statistics stats = cacheStatsLoggingService.getStatistics();
        long l2HitsBefore = stats.getSecondLevelCacheHitCount();
        long l2MissesBefore = stats.getSecondLevelCacheMissCount();
        long l2PutsBefore = stats.getSecondLevelCachePutCount();
        long qHitsBefore = stats.getQueryCacheHitCount();
        long qMissesBefore = stats.getQueryCacheMissCount();
        long qPutsBefore = stats.getQueryCachePutCount();

        try {
            return joinPoint.proceed();
        } finally {
            long l2HitsAfter = stats.getSecondLevelCacheHitCount();
            long l2MissesAfter = stats.getSecondLevelCacheMissCount();
            long l2PutsAfter = stats.getSecondLevelCachePutCount();
            long qHitsAfter = stats.getQueryCacheHitCount();
            long qMissesAfter = stats.getQueryCacheMissCount();
            long qPutsAfter = stats.getQueryCachePutCount();

            log.info(
                    "[L2 Cache Stats] {} | delta: L2(hits={}, misses={}, puts={}), Query(hits={}, misses={}, puts={}) | total: L2(hits={}, misses={}, puts={}), Query(hits={}, misses={})",
                    joinPoint.getSignature().toShortString(),
                    l2HitsAfter - l2HitsBefore,
                    l2MissesAfter - l2MissesBefore,
                    l2PutsAfter - l2PutsBefore,
                    qHitsAfter - qHitsBefore,
                    qMissesAfter - qMissesBefore,
                    qPutsAfter - qPutsBefore,
                    l2HitsAfter,
                    l2MissesAfter,
                    l2PutsAfter,
                    qHitsAfter,
                    qMissesAfter
            );
        }
    }
}
