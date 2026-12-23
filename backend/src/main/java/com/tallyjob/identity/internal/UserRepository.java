package com.tallyjob.identity.internal;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

public interface UserRepository extends Repository<User, UUID> {
    Optional<User> findById(UUID id);
    Optional<User> findByAuthSubject(String authSubject);
    User save(User user);
}
