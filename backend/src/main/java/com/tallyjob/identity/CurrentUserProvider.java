package com.tallyjob.identity;

import com.tallyjob.identity.internal.User;
import com.tallyjob.identity.internal.UserRepository;
import com.tallyjob.shared.web.AuthenticationFailedException;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

/** Public API to resolve the authenticated active owner from the SecurityContext JWT claim {@code sub}. */
@Service
public class CurrentUserProvider {
    public record AuthenticatedUser(UUID id, String authSubject, String displayName) {}

    private final UserRepository users;

    public CurrentUserProvider(UserRepository users) {
        this.users = users;
    }

    public UUID requireCurrentUserId() {
        return requireCurrentUser().id();
    }

    public AuthenticatedUser requireCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwtAuth) || !authentication.isAuthenticated()) {
            throw new AuthenticationFailedException("Authentication required");
        }
        String subject = jwtAuth.getToken().getSubject();
        UUID userId;
        try {
            if (subject == null || subject.isBlank()) {
                throw new IllegalArgumentException("Empty subject");
            }
            userId = UUID.fromString(subject);
        } catch (IllegalArgumentException invalid) {
            throw new AuthenticationFailedException("Invalid authentication token");
        }
        User user = users.findById(userId)
                .filter(User::isActive)
                .orElseThrow(() -> new AuthenticationFailedException("Authenticated user is not active"));
        return new AuthenticatedUser(user.getId(), user.getAuthSubject(), user.getDisplayName());
    }
}
