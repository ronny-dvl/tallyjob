package com.tallyjob.identity;

import com.tallyjob.identity.internal.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Internal existence check, not authentication or authorization. Called inside a transaction. */
@Service
public class UserDirectory {
    private final EntityManager em;

    public UserDirectory(EntityManager em) { this.em = em; }

    public void requireExistingUser(UUID userId) {
        if (userId == null || em.find(User.class, userId, LockModeType.PESSIMISTIC_READ) == null) {
            throw new IllegalArgumentException("Existing user required");
        }
    }
}
