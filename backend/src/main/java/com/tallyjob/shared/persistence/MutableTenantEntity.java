package com.tallyjob.shared.persistence;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@MappedSuperclass
public abstract class MutableTenantEntity extends TenantEntity {
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "lock_version", nullable = false)
    private long lockVersion;

    protected MutableTenantEntity() {}
    protected MutableTenantEntity(UUID userId) { super(userId); }

    @PrePersist
    protected void initializeUpdatedAt() { updatedAt = getCreatedAt(); }

    @PreUpdate
    protected void updateTimestamp() {
        updatedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public Instant getUpdatedAt() { return updatedAt; }
    public long getLockVersion() { return lockVersion; }
}
