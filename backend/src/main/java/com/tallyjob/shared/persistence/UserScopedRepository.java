package com.tallyjob.shared.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Internal persistence API: intentionally no unscoped findById, findAll or delete methods. */
@NoRepositoryBean
@Transactional(readOnly = true)
public interface UserScopedRepository<T extends TenantEntity> extends Repository<T, UUID> {
    Optional<T> findByUserIdAndId(UUID userId, UUID id);
    Page<T> findAllByUserId(UUID userId, Pageable pageable);

    @Transactional
    <S extends T> S save(S entity);
}
