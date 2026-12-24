package com.tallyjob.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.tallyjob.analysis.internal.AnalysisPriority;
import com.tallyjob.analysis.internal.AnalysisProvider;
import com.tallyjob.analysis.internal.JobAnalysis;
import com.tallyjob.analysis.internal.JobAnalysisRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public facade for append-only job analysis snapshot recording and owner-scoped queries. */
@Service
public class AnalysisCatalog {
    public record AnalysisImportData(
            String aiProvider,
            String aiModel,
            String analyzedAtRaw,
            String recommendedResumeExternalRef,
            UUID recommendedResumeId,
            UUID recommendedResumeVersionId,
            Short recommendedScore,
            Boolean recommendApplication,
            String applicationPriority,
            JsonNode details
    ) {}

    public record JobAnalysisView(
            UUID id,
            UUID jobId,
            UUID importItemId,
            String aiProvider,
            String aiModel,
            String analyzedAtRaw,
            Instant analyzedAt,
            String recommendedResumeExternalRef,
            UUID recommendedResumeId,
            UUID recommendedResumeVersionId,
            Short recommendedScore,
            Boolean recommendApplication,
            String applicationPriority,
            JsonNode details,
            Instant createdAt
    ) {}

    private final JobAnalysisRepository analyses;
    private final EntityManager em;

    public AnalysisCatalog(JobAnalysisRepository analyses, EntityManager em) {
        this.analyses = analyses;
        this.em = em;
    }

    public UUID recordForImport(UUID userId, UUID jobId, UUID importItemId, AnalysisImportData data) {
        AnalysisProvider provider = parseProvider(data.aiProvider());
        Instant analyzedAt = parseInstant(data.analyzedAtRaw());
        AnalysisPriority priority = parsePriority(data.applicationPriority());
        JobAnalysis snapshot = new JobAnalysis(
                userId,
                jobId,
                importItemId,
                provider,
                data.aiModel(),
                data.analyzedAtRaw(),
                analyzedAt,
                data.recommendedResumeExternalRef(),
                data.recommendedResumeId(),
                data.recommendedResumeVersionId(),
                data.recommendedScore(),
                data.recommendApplication(),
                priority,
                data.details()
        );
        snapshot = analyses.save(snapshot);
        em.flush();
        return snapshot.getId();
    }

    @Transactional(readOnly = true)
    public List<JobAnalysisView> listByJobId(UUID userId, UUID jobId) {
        return analyses.findAllByUserIdAndJobIdOrderByCreatedAtDescIdDesc(userId, jobId)
                .stream()
                .map(AnalysisCatalog::toView)
                .toList();
    }

    private static JobAnalysisView toView(JobAnalysis analysis) {
        return new JobAnalysisView(
                analysis.getId(),
                analysis.getJobId(),
                analysis.getImportItemId(),
                analysis.getAiProvider().name(),
                analysis.getAiModel(),
                analysis.getAnalyzedAtRaw(),
                analysis.getAnalyzedAt(),
                analysis.getRecommendedResumeExternalRef(),
                analysis.getRecommendedResumeId(),
                analysis.getRecommendedResumeVersionId(),
                analysis.getRecommendedScore(),
                analysis.getRecommendApplication(),
                analysis.getApplicationPriority() == null ? null : analysis.getApplicationPriority().name(),
                analysis.getDetails(),
                analysis.getCreatedAt()
        );
    }

    private static AnalysisProvider parseProvider(String value) {
        if (value == null || value.isBlank()) {
            return AnalysisProvider.UNKNOWN;
        }
        try {
            return AnalysisProvider.valueOf(value);
        } catch (IllegalArgumentException unknown) {
            return AnalysisProvider.UNKNOWN;
        }
    }

    private static AnalysisPriority parsePriority(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return AnalysisPriority.valueOf(value);
    }

    private static Instant parseInstant(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw).toInstant();
        } catch (DateTimeParseException notAnOffsetDateTime) {
            return null;
        }
    }
}
