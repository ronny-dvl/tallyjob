package com.tallyjob.curriculum.internal;

import jakarta.persistence.*;
import com.tallyjob.shared.persistence.TenantEntity;
import java.util.*;
import org.hibernate.annotations.Immutable;

@Entity
@Table(name = "resume_versions")
@Immutable
public class ResumeVersion extends TenantEntity {

    @Column(name = "resume_id", nullable = false, updatable = false)
    private UUID resumeId;

    @Column(name = "version_number", nullable = false, updatable = false)
    private int versionNumber;

    @Column(name = "content_hash", updatable = false, columnDefinition = "text")
    private String contentHash;

    @Column(name = "storage_key", updatable = false, columnDefinition = "text")
    private String storageKey;

    @Column(name = "description", updatable = false, columnDefinition = "text")
    private String description;

    protected ResumeVersion() {}

    public ResumeVersion(UUID userId, UUID resumeId, int versionNumber,
            String contentHash, String storageKey, String description) {
        super(userId);
        this.resumeId = Objects.requireNonNull(resumeId, "resumeId");
        this.versionNumber = versionNumber;
        this.contentHash = contentHash;
        this.storageKey = storageKey;
        this.description = description;
    }

    public UUID getResumeId() { return resumeId; }

    public int getVersionNumber() { return versionNumber; }

    public String getContentHash() { return contentHash; }

    public String getStorageKey() { return storageKey; }

    public String getDescription() { return description; }
}
