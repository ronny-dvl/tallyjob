package com.tallyjob.analysis.internal;

import jakarta.persistence.*;
import com.tallyjob.shared.persistence.TenantEntity;
import java.util.Objects;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import org.hibernate.annotations.Immutable;

@Entity
@Table(name = "job_analyses")
@Immutable
public class JobAnalysis extends TenantEntity {

    @Column(name = "job_id", nullable = false, updatable = false)
    private UUID jobId;

    @Column(name = "import_item_id", nullable = false, updatable = false)
    private UUID importItemId;

    @Enumerated(EnumType.STRING)
    @Column(name = "ai_provider", nullable = false, updatable = false, columnDefinition = "text")
    private AnalysisProvider aiProvider;

    @Column(name = "ai_model", updatable = false, columnDefinition = "text")
    private String aiModel;

    @Column(name = "analyzed_at_raw", updatable = false, columnDefinition = "text")
    private String analyzedAtRaw;

    @Column(name = "analyzed_at", updatable = false)
    private Instant analyzedAt;

    @Column(name = "recommended_resume_external_ref", updatable = false, columnDefinition = "text")
    private String recommendedResumeExternalRef;

    @Column(name = "recommended_resume_id", updatable = false)
    private UUID recommendedResumeId;

    @Column(name = "recommended_resume_version_id", updatable = false)
    private UUID recommendedResumeVersionId;

    @Column(name = "recommended_score", updatable = false)
    private Short recommendedScore;

    @Column(name = "recommend_application", updatable = false)
    private Boolean recommendApplication;

    @Enumerated(EnumType.STRING)
    @Column(name = "application_priority", updatable = false, columnDefinition = "text")
    private AnalysisPriority applicationPriority;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details", nullable = false, updatable = false, columnDefinition = "jsonb")
    private JsonNode details;

    protected JobAnalysis() {}

    public JobAnalysis(UUID userId, UUID jobId, UUID importItemId, AnalysisProvider aiProvider,
            String aiModel, String analyzedAtRaw, Instant analyzedAt, String recommendedResumeExternalRef,
            UUID recommendedResumeId, UUID recommendedResumeVersionId, Short recommendedScore,
            Boolean recommendApplication, AnalysisPriority applicationPriority, JsonNode details) {
        super(userId);
        this.jobId = Objects.requireNonNull(jobId, "jobId");
        this.importItemId = Objects.requireNonNull(importItemId, "importItemId");
        this.aiProvider = Objects.requireNonNull(aiProvider, "aiProvider");
        this.aiModel = aiModel;
        this.analyzedAtRaw = analyzedAtRaw;
        this.analyzedAt = analyzedAt;
        this.recommendedResumeExternalRef = recommendedResumeExternalRef;
        this.recommendedResumeId = recommendedResumeId;
        this.recommendedResumeVersionId = recommendedResumeVersionId;
        this.recommendedScore = recommendedScore;
        this.recommendApplication = recommendApplication;
        this.applicationPriority = applicationPriority;
        this.details = Objects.requireNonNull(details, "details").deepCopy();
    }

    public UUID getJobId() { return jobId; }

    public UUID getImportItemId() { return importItemId; }

    public AnalysisProvider getAiProvider() { return aiProvider; }

    public String getAiModel() { return aiModel; }

    public String getAnalyzedAtRaw() { return analyzedAtRaw; }

    public Instant getAnalyzedAt() { return analyzedAt; }

    public String getRecommendedResumeExternalRef() { return recommendedResumeExternalRef; }

    public UUID getRecommendedResumeId() { return recommendedResumeId; }

    public UUID getRecommendedResumeVersionId() { return recommendedResumeVersionId; }

    public Short getRecommendedScore() { return recommendedScore; }

    public Boolean getRecommendApplication() { return recommendApplication; }

    public AnalysisPriority getApplicationPriority() { return applicationPriority; }

    public JsonNode getDetails() { return details == null ? null : details.deepCopy(); }
}
