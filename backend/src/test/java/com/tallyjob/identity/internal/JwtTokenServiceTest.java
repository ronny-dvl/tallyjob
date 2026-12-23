package com.tallyjob.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

class JwtTokenServiceTest {
    private static final String SECRET = "synthetic-unit-test-secret-with-more-than-32-bytes!";
    private static final String OTHER_SECRET = "another-synthetic-unit-test-secret-32-bytes-long!";

    @Test
    void issuesAndDecodesHs256TokenWithExpectedClaims() {
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
        AuthProperties props = properties(SECRET, Duration.ofHours(24));
        JwtTokenService service = new JwtTokenService(encoder(SECRET), decoder(SECRET), props, fixedClock);

        UUID userId = UUID.randomUUID();
        JwtTokenService.IssuedToken issued = service.issueToken(userId);
        Jwt decoded = service.decode(issued.accessToken());

        assertThat(issued.expiresInSeconds()).isEqualTo(86400L);
        assertThat(decoded.getSubject()).isEqualTo(userId.toString());
        assertThat(decoded.getIssuedAt()).isEqualTo(now);
        assertThat(decoded.getExpiresAt()).isEqualTo(now.plus(Duration.ofHours(24)));
    }

    @Test
    void rejectsShortOrBlankSecretsAtStartup() {
        assertThatThrownBy(() -> JwtTokenService.secretKeyFrom(null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> JwtTokenService.secretKeyFrom("   "))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> JwtTokenService.secretKeyFrom("short-secret-31-bytes-123456789"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> properties("short", Duration.ofHours(1)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsExpiredTokenAndWrongSignature() {
        Instant past = Instant.now().minus(Duration.ofHours(2));
        Clock pastClock = Clock.fixed(past, ZoneOffset.UTC);
        AuthProperties props = properties(SECRET, Duration.ofMinutes(30));
        JwtTokenService expiredIssuer = new JwtTokenService(encoder(SECRET), decoder(SECRET), props, pastClock);
        JwtTokenService.IssuedToken expired = expiredIssuer.issueToken(UUID.randomUUID());

        assertThatThrownBy(() -> decoder(SECRET).decode(expired.accessToken()))
                .isInstanceOf(JwtValidationException.class);

        JwtTokenService validIssuer = new JwtTokenService(
                encoder(SECRET), decoder(SECRET), properties(SECRET, Duration.ofHours(1)), Clock.systemUTC());
        JwtTokenService.IssuedToken valid = validIssuer.issueToken(UUID.randomUUID());
        assertThatThrownBy(() -> decoder(OTHER_SECRET).decode(valid.accessToken()))
                .isInstanceOf(RuntimeException.class);
    }

    private static AuthProperties properties(String secret, Duration expiration) {
        String hash = new BCryptPasswordEncoder().encode("synthetic-pass");
        return new AuthProperties("local-owner", "Owner", "admin", hash, secret, expiration, List.of());
    }

    private static JwtEncoder encoder(String secret) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(JwtTokenService.secretKeyFrom(secret)));
    }

    private static JwtDecoder decoder(String secret) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(JwtTokenService.secretKeyFrom(secret))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        return decoder;
    }
}
