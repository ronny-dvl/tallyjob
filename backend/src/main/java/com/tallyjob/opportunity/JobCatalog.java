package com.tallyjob.opportunity;

import com.fasterxml.jackson.databind.JsonNode;
import com.tallyjob.opportunity.internal.Job;
import com.tallyjob.opportunity.internal.JobFieldMerger;
import com.tallyjob.opportunity.internal.JobRepository;
import com.tallyjob.opportunity.internal.JobUrlCanonicalizer;
import com.tallyjob.shared.domain.Platform;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Public facade for owner-scoped job matching, merging, and disposition during import processing. */
@Service
public class JobCatalog {
    private static final int MAX_EXTERNAL_ID_BYTES = 255;

    public record JobImportData(
            Platform sourcePlatform,
            String externalId,
            String jobUrl,
            String company,
            String title,
            String location,
            String workModel,
            String seniority,
            String employmentType,
            String workSchedule,
            LocalDate postedOn,
            String postedAtRelative,
            String description,
            JsonNode salary,
            List<String> responsibilities,
            List<String> requiredQualifications,
            List<String> preferredQualifications,
            List<String> benefits
    ) {}

    public record UpsertResult(UUID jobId, boolean created, String reviewCode, String reviewPath) {
        public boolean requiresReview() {
            return reviewCode != null;
        }
    }

    private final JobRepository jobs;
    private final EntityManager em;

    public JobCatalog(JobRepository jobs, EntityManager em) {
        this.jobs = jobs;
        this.em = em;
    }

    public UpsertResult upsertForImport(UUID userId, UUID importItemId, JobImportData data) {
        String externalId = normalizeBlank(data.externalId());
        if (externalId != null && externalId.getBytes(StandardCharsets.UTF_8).length > MAX_EXTERNAL_ID_BYTES) {
            return new UpsertResult(null, false, "EXTERNAL_ID_LIMIT", "$.externalId");
        }
        String canonicalUrl = JobUrlCanonicalizer.canonicalize(data.jobUrl());
        Platform platform = data.sourcePlatform() == null ? Platform.UNKNOWN : data.sourcePlatform();

        Optional<Job> existing = Optional.empty();
        if (platform != Platform.UNKNOWN) {
            Optional<Job> byExternalId = externalId != null
                    ? jobs.findByUserIdAndSourcePlatformAndExternalId(userId, platform, externalId)
                    : Optional.empty();
            Optional<Job> byCanonicalUrl = canonicalUrl != null
                    ? jobs.findByUserIdAndSourcePlatformAndCanonicalUrl(userId, platform, canonicalUrl)
                    : Optional.empty();
            if (byExternalId.isPresent() && byCanonicalUrl.isPresent()
                    && !byExternalId.get().getId().equals(byCanonicalUrl.get().getId())) {
                return new UpsertResult(null, false, "AMBIGUOUS_JOB_MATCH", "$");
            }
            existing = byExternalId.or(() -> byCanonicalUrl);
        }

        boolean created = existing.isEmpty();
        Job job = existing.orElseGet(() -> new Job(userId));
        JobFieldMerger.merge(job, data, externalId, canonicalUrl, importItemId, Instant.now());
        job = jobs.save(job);
        em.flush();
        return new UpsertResult(job.getId(), created, null, null);
    }

    public void applySkippedDisposition(UUID userId, UUID jobId, UUID importItemId) {
        Job job = jobs.findByUserIdAndId(userId, jobId)
                .orElseThrow(() -> new IllegalStateException("Job not found for owner"));
        if (JobFieldMerger.applySkippedDisposition(job, importItemId, Instant.now())) {
            jobs.save(job);
            em.flush();
        }
    }

    private static String normalizeBlank(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
