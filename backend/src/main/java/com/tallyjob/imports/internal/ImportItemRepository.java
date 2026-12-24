package com.tallyjob.imports.internal;

import com.tallyjob.shared.persistence.UserScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface ImportItemRepository extends UserScopedRepository<ImportItem> {
    Optional<ImportItem> findByUserIdAndBatchIdAndItemNumber(UUID userId, UUID batchId, int itemNumber);
    long countByUserIdAndBatchId(UUID userId, UUID batchId);
    Optional<ImportItem> findFirstByUserIdAndEffectKeyOrderByCreatedAtAscIdAsc(UUID userId, String effectKey);
    Optional<ImportItem> findFirstByUserIdAndEffectKeyAndStatusOrderByCreatedAtAscIdAsc(UUID userId, String effectKey, ImportItemStatus status);
    java.util.List<ImportItem> findAllByUserIdAndEffectKey(UUID userId, String effectKey);
    java.util.List<ImportItem> findAllByUserIdAndBatchIdOrderByItemNumberAsc(UUID userId, UUID batchId);
    org.springframework.data.domain.Page<ImportItem> findAllByUserIdAndBatchId(UUID userId, UUID batchId, org.springframework.data.domain.Pageable pageable);
    org.springframework.data.domain.Page<ImportItem> findAllByUserIdAndStatusOrderByCreatedAtDescIdDesc(UUID userId, ImportItemStatus status, org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query(
            "SELECT i.batchId, i.status, COUNT(i) FROM ImportItem i WHERE i.userId = :userId AND i.batchId IN :batchIds GROUP BY i.batchId, i.status")
    java.util.List<Object[]> countStatusesByBatchIds(
            @org.springframework.data.repository.query.Param("userId") UUID userId,
            @org.springframework.data.repository.query.Param("batchIds") java.util.Collection<UUID> batchIds);
}
