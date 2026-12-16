package com.p3319.lab2.config;

import javax.sql.DataSource;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

import com.alibaba.druid.pool.DruidDataSource;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Logs active DataSource pool configuration at startup to confirm Druid initialization.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class DataSourceDiagnosticsConfig {

    private final DataSource dataSource;

    @EventListener(ApplicationReadyEvent.class)
    public void logDataSourceInfo() {
        if (dataSource instanceof DruidDataSource druid) {
            log.info(
                    "[Druid Pool] Active DataSource: {} | initialSize={}, minIdle={}, maxActive={}, maxWait={}ms, validationQuery='{}'",
                    druid.getClass().getName(),
                    druid.getInitialSize(),
                    druid.getMinIdle(),
                    druid.getMaxActive(),
                    druid.getMaxWait(),
                    druid.getValidationQuery()
            );
        } else {
            log.warn("[Druid Pool] Unexpected DataSource type: {}", dataSource.getClass().getName());
        }
    }
}
