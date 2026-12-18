package com.tallyjob.imports.internal;

import com.tallyjob.shared.persistence.UserScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface ImportBatchRepository extends UserScopedRepository<ImportBatch> {
    Optional<ImportBatch> findByUserIdAndFileSha256(UUID userId, String fileSha256);
}
