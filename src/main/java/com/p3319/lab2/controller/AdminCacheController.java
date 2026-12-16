package com.p3319.lab2.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.p3319.lab2.dto.cache.CacheLoggingStatusResponse;
import com.p3319.lab2.dto.cache.CacheLoggingToggleRequest;
import com.p3319.lab2.dto.cache.CacheStatsResponse;
import com.p3319.lab2.service.CacheStatsLoggingService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/admin/cache")
@RequiredArgsConstructor
public class AdminCacheController {

    private final CacheStatsLoggingService cacheStatsLoggingService;

    @GetMapping("/logging")
    public ResponseEntity<CacheLoggingStatusResponse> getLoggingStatus() {
        return ResponseEntity.ok(new CacheLoggingStatusResponse(cacheStatsLoggingService.isEnabled()));
    }

    @PutMapping("/logging")
    public ResponseEntity<CacheLoggingStatusResponse> setLoggingStatus(
            @Valid @RequestBody CacheLoggingToggleRequest request) {
        boolean updated = cacheStatsLoggingService.setEnabled(request.enabled());
        return ResponseEntity.ok(new CacheLoggingStatusResponse(updated));
    }

    @GetMapping("/stats")
    public ResponseEntity<CacheStatsResponse> getCacheStats() {
        return ResponseEntity.ok(cacheStatsLoggingService.getStatsSnapshot());
    }
}
