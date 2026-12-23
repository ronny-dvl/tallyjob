package com.tallyjob.identity.internal;

import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Idempotently finds or provisions the single local owner account in the users table. */
@Service
public class OwnerAccountProvisioner {
    private final UserRepository users;
    private final AuthProperties properties;
    private final TransactionTemplate requiresNew;

    public OwnerAccountProvisioner(
            UserRepository users,
            AuthProperties properties,
            PlatformTransactionManager transactionManager
    ) {
        this.users = users;
        this.properties = properties;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public User findOrCreateOwner() {
        Optional<User> existing = users.findByAuthSubject(properties.ownerSubject());
        if (existing.isPresent()) {
            return existing.get();
        }
        try {
            return requiresNew.execute(tx -> users.findByAuthSubject(properties.ownerSubject())
                    .orElseGet(() -> users.save(new User(properties.ownerSubject(), properties.ownerDisplayName()))));
        } catch (DataIntegrityViolationException race) {
            return requiresNew.execute(tx -> users.findByAuthSubject(properties.ownerSubject())
                    .orElseThrow(() -> race));
        }
    }
}
