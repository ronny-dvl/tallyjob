package com.tallyjob.application.internal;

import com.tallyjob.shared.persistence.UserScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface ApplicationRepository extends UserScopedRepository<Application> {
    Optional<Application> findByUserIdAndJobId(UUID userId, UUID jobId);
    java.util.List<Application> findAllByUserIdAndJobIdIn(UUID userId, java.util.Collection<UUID> jobIds);

    @org.springframework.data.jpa.repository.Query("SELECT a.jobId FROM Application a WHERE a.userId = :userId")
    java.util.List<UUID> findAllJobIdsByUserId(@org.springframework.data.repository.query.Param("userId") UUID userId);
}
