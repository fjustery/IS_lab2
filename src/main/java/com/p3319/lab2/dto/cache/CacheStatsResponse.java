package com.p3319.lab2.dto.cache;

public record CacheStatsResponse(
        boolean loggingEnabled,
        long secondLevelCacheHitCount,
        long secondLevelCacheMissCount,
        long secondLevelCachePutCount,
        long queryCacheHitCount,
        long queryCacheMissCount,
        long queryCachePutCount,
        double secondLevelHitRatio
) {
}
