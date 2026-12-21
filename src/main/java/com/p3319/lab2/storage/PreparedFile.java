package com.p3319.lab2.storage;

public record PreparedFile(
        String transactionId,
        String stagingKey,
        String committedKey,
        String originalFileName) {
}
