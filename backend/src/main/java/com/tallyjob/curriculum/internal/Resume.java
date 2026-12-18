package com.tallyjob.curriculum.internal;

import jakarta.persistence.*;
import com.tallyjob.shared.persistence.MutableTenantEntity;
import java.util.*;
import java.time.Instant;

@Entity
@Table(name = "resumes")
public class Resume extends MutableTenantEntity {

    @Column(name = "external_ref", columnDefinition = "text")
    private String externalRef;

    @Column(name = "label", nullable = false, columnDefinition = "text")
    private String label;

    @Enumerated(EnumType.STRING)
    @Column(name = "resume_type", columnDefinition = "text")
    private ResumeType resumeType;

    @Column(name = "archived_at")
    private Instant archivedAt;

    protected Resume() {}

    public Resume(UUID userId, String label, String externalRef) {
        super(userId);
        this.label = Objects.requireNonNull(label, "label");
        this.externalRef = externalRef;
    }

    public String getExternalRef() { return externalRef; }
    public void setExternalRef(String externalRef) { this.externalRef = externalRef; }

    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }

    public ResumeType getResumeType() { return resumeType; }
    public void setResumeType(ResumeType resumeType) { this.resumeType = resumeType; }

    public Instant getArchivedAt() { return archivedAt; }
    public void setArchivedAt(Instant archivedAt) { this.archivedAt = archivedAt; }
}
