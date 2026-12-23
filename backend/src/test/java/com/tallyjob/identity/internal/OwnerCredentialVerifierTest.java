package com.tallyjob.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class OwnerCredentialVerifierTest {

    @Test
    void verifiesMatchingCredentialsAndRejectsInvalidOrMissingInputs() {
        PasswordEncoder encoder = new BCryptPasswordEncoder();
        String hash = encoder.encode("synthetic-secret-pass");
        AuthProperties props = new AuthProperties(
                "local-owner",
                "Owner",
                "synthetic-admin",
                hash,
                "synthetic-unit-test-secret-with-more-than-32-bytes!",
                Duration.ofHours(24),
                List.of()
        );
        OwnerCredentialVerifier verifier = new OwnerCredentialVerifier(props, encoder);

        assertThat(verifier.verify("synthetic-admin", "synthetic-secret-pass")).isTrue();
        assertThat(verifier.verify("synthetic-admin", "wrong-password")).isFalse();
        assertThat(verifier.verify("other-user", "synthetic-secret-pass")).isFalse();
        assertThat(verifier.verify(null, "synthetic-secret-pass")).isFalse();
        assertThat(verifier.verify("synthetic-admin", null)).isFalse();
        assertThat(verifier.verify("", "")).isFalse();
    }
}
