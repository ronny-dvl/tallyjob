package com.tallyjob.identity.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Constant-time username check paired with BCrypt password verification (no short-circuit). */
@Component
public class OwnerCredentialVerifier {
    private final AuthProperties properties;
    private final PasswordEncoder passwordEncoder;

    public OwnerCredentialVerifier(AuthProperties properties, PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.passwordEncoder = passwordEncoder;
    }

    public boolean verify(String username, String rawPassword) {
        if (username == null || rawPassword == null) {
            return false;
        }
        boolean usernameMatches = MessageDigest.isEqual(
                properties.username().getBytes(StandardCharsets.UTF_8),
                username.getBytes(StandardCharsets.UTF_8)
        );
        boolean passwordMatches = passwordEncoder.matches(rawPassword, properties.passwordHash());
        return usernameMatches && passwordMatches;
    }
}
