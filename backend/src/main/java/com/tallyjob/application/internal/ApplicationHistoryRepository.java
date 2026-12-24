package com.tallyjob.application.internal;

import com.tallyjob.shared.persistence.UserScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface ApplicationHistoryRepository extends UserScopedRepository<ApplicationHistory> {
    Optional<ApplicationHistory> findByUserIdAndApplicationIdAndImportItemId(UUID userId, UUID applicationId, UUID importItemId);
    java.util.List<ApplicationHistory> findAllByUserIdAndApplicationIdOrderByCreatedAtAscIdAsc(UUID userId, UUID applicationId);
    org.springframework.data.domain.Page<ApplicationHistory> findAllByUserIdAndApplicationId(UUID userId, UUID applicationId, org.springframework.data.domain.Pageable pageable);
}
