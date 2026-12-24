package com.tallyjob.analysis.internal;

import com.tallyjob.shared.persistence.UserScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface JobAnalysisRepository extends UserScopedRepository<JobAnalysis> {
    Optional<JobAnalysis> findByUserIdAndImportItemId(UUID userId, UUID importItemId);
    java.util.List<JobAnalysis> findAllByUserIdAndJobIdOrderByCreatedAtDescIdDesc(UUID userId, UUID jobId);
    org.springframework.data.domain.Page<JobAnalysis> findAllByUserIdAndJobId(UUID userId, UUID jobId, org.springframework.data.domain.Pageable pageable);
}
