package com.tallyjob.opportunity.internal;

import com.tallyjob.shared.persistence.UserScopedRepository;
import com.tallyjob.shared.domain.Platform;
import java.util.Optional;
import java.util.UUID;

public interface JobRepository extends UserScopedRepository<Job> {
    Optional<Job> findByUserIdAndSourcePlatformAndExternalId(UUID userId, Platform sourcePlatform, String externalId);
    Optional<Job> findByUserIdAndSourcePlatformAndCanonicalUrl(UUID userId, Platform sourcePlatform, String canonicalUrl);
    java.util.List<Job> findAllByUserIdAndIdIn(UUID userId, java.util.Collection<UUID> ids);
}
