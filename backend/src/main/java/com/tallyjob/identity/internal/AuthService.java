package com.tallyjob.identity.internal;

import com.tallyjob.shared.web.AuthenticationFailedException;
import org.springframework.stereotype.Service;

@Service
public class AuthService {
    public record LoginResult(String accessToken, String tokenType, long expiresInSeconds) {}

    private final OwnerCredentialVerifier credentialVerifier;
    private final OwnerAccountProvisioner ownerProvisioner;
    private final JwtTokenService jwtTokenService;

    public AuthService(
            OwnerCredentialVerifier credentialVerifier,
            OwnerAccountProvisioner ownerProvisioner,
            JwtTokenService jwtTokenService
    ) {
        this.credentialVerifier = credentialVerifier;
        this.ownerProvisioner = ownerProvisioner;
        this.jwtTokenService = jwtTokenService;
    }

    public LoginResult login(String username, String password) {
        if (!credentialVerifier.verify(username, password)) {
            throw new AuthenticationFailedException("Invalid credentials");
        }
        User owner = ownerProvisioner.findOrCreateOwner();
        if (!owner.isActive()) {
            throw new AuthenticationFailedException("User account is inactive");
        }
        JwtTokenService.IssuedToken issued = jwtTokenService.issueToken(owner.getId());
        return new LoginResult(issued.accessToken(), "Bearer", issued.expiresInSeconds());
    }
}
