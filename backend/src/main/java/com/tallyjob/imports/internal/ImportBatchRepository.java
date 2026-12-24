package com.tallyjob.imports.internal;

import com.tallyjob.shared.persistence.UserScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface ImportBatchRepository extends UserScopedRepository<ImportBatch> {
    Optional<ImportBatch> findByUserIdAndFileSha256(UUID userId, String fileSha256);
    java.util.List<ImportBatch> findAllByUserIdAndContractTypeAndExternalBatchId(UUID userId, ContractType contractType, String externalBatchId);
    org.springframework.data.domain.Page<ImportBatch> findAllByUserIdOrderByCreatedAtDescIdDesc(UUID userId, org.springframework.data.domain.Pageable pageable);
}
