package com.tallyjob.identity.internal;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "tallyjob.auth")
public record AuthProperties(
        String ownerSubject,
        String ownerDisplayName,
        String username,
        String passwordHash,
        String jwtSecret,
        Duration jwtExpiration,
        List<String> corsAllowedOrigins
) {
    public AuthProperties {
        requireNonBlank(ownerSubject, "tallyjob.auth.owner-subject");
        requireNonBlank(username, "tallyjob.auth.username");
        requireNonBlank(passwordHash, "tallyjob.auth.password-hash");
        requireNonBlank(jwtSecret, "tallyjob.auth.jwt-secret");
        if (jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("tallyjob.auth.jwt-secret must be at least 32 UTF-8 bytes for HS256");
        }
        if (jwtExpiration == null || jwtExpiration.isZero() || jwtExpiration.isNegative()) {
            throw new IllegalStateException("tallyjob.auth.jwt-expiration must be a positive duration");
        }
        corsAllowedOrigins = corsAllowedOrigins == null ? List.of() : List.copyOf(corsAllowedOrigins);
    }

    private static void requireNonBlank(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(property + " must not be blank");
        }
    }
}
