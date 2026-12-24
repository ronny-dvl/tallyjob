package com.tallyjob.curriculum.internal;

import com.tallyjob.shared.persistence.UserScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface ResumeVersionRepository extends UserScopedRepository<ResumeVersion> {
    Optional<ResumeVersion> findByUserIdAndResumeIdAndVersionNumber(UUID userId, UUID resumeId, int versionNumber);
    Optional<ResumeVersion> findFirstByUserIdAndResumeIdOrderByVersionNumberDesc(UUID userId, UUID resumeId);
    java.util.List<ResumeVersion> findAllByUserIdOrderByVersionNumberDesc(UUID userId);
}
