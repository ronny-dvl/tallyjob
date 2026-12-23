package com.tallyjob.identity.internal;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/** Issues and decodes HS256 JWT tokens for the authenticated owner. */
@Service
public class JwtTokenService {
    public record IssuedToken(String accessToken, long expiresInSeconds) {}

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final AuthProperties properties;
    private final Clock clock;

    public JwtTokenService(JwtEncoder encoder, JwtDecoder decoder, AuthProperties properties, Clock clock) {
        this.encoder = encoder;
        this.decoder = decoder;
        this.properties = properties;
        this.clock = clock;
    }

    public IssuedToken issueToken(UUID userId) {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.jwtExpiration());
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(token, properties.jwtExpiration().toSeconds());
    }

    public Jwt decode(String token) {
        return decoder.decode(token);
    }

    public static SecretKey secretKeyFrom(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("tallyjob.auth.jwt-secret must not be blank");
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("tallyjob.auth.jwt-secret must be at least 32 UTF-8 bytes for HS256");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }
}
