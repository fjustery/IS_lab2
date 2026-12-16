package com.p3319.lab2.dto.cache;

import jakarta.validation.constraints.NotNull;

public record CacheLoggingToggleRequest(
        @NotNull(message = "enabled must not be null")
        Boolean enabled
) {
}
