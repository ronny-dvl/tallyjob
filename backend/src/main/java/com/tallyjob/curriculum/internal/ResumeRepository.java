package com.tallyjob.curriculum.internal;

import com.tallyjob.shared.persistence.UserScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface ResumeRepository extends UserScopedRepository<Resume> {
    Optional<Resume> findByUserIdAndExternalRef(UUID userId, String externalRef);
    java.util.List<Resume> findAllByUserIdOrderByCreatedAtAscIdAsc(UUID userId);
}
