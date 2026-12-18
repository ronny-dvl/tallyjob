package com.tallyjob.application.internal;

import com.tallyjob.shared.persistence.UserScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface ApplicationRepository extends UserScopedRepository<Application> {
    Optional<Application> findByUserIdAndJobId(UUID userId, UUID jobId);
}
