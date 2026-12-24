package com.tallyjob.opportunity;

import com.fasterxml.jackson.databind.JsonNode;
import com.tallyjob.opportunity.internal.Job;
import com.tallyjob.opportunity.internal.JobDisposition;
import com.tallyjob.opportunity.internal.JobFieldMerger;
import com.tallyjob.opportunity.internal.JobRepository;
import com.tallyjob.opportunity.internal.JobUrlCanonicalizer;
import com.tallyjob.opportunity.internal.Seniority;
import com.tallyjob.opportunity.internal.WorkModel;
import com.tallyjob.shared.domain.Platform;
import com.tallyjob.shared.web.BadRequestException;
import com.tallyjob.shared.web.ConflictException;
import com.tallyjob.shared.web.PageResponse;
import com.tallyjob.shared.web.ResourceNotFoundException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public facade for owner-scoped job matching, merging, querying, and disposition updates. */
@Service
public class JobCatalog {
    private static final int MAX_EXTERNAL_ID_BYTES = 255;
    private static final int MAX_PAGE_SIZE = 100;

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

    public record JobBrief(
            UUID id,
            String company,
            String title,
            Platform sourcePlatform,
            String workModel,
            String seniority,
            String location,
            String jobUrl,
            String disposition,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record JobDetail(
            UUID id,
            String company,
            String title,
            String location,
            Platform sourcePlatform,
            String externalId,
            String jobUrl,
            String canonicalUrl,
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
            List<String> benefits,
            String disposition,
            Map<String, Object> fieldSources,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record JobFilter(
            String search,
            Platform sourcePlatform,
            String workModel,
            String seniority,
            String disposition,
            Boolean hasApplication,
            Set<UUID> appliedJobIds
    ) {}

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

    @Transactional(readOnly = true)
    public PageResponse<JobBrief> listJobs(UUID userId, JobFilter filter, int page, int size) {
        validatePage(page, size);
        WorkModel workModel = parseEnum(filter.workModel(), WorkModel.class, "workModel");
        Seniority seniority = parseEnum(filter.seniority(), Seniority.class, "seniority");
        JobDisposition disposition = parseEnum(filter.disposition(), JobDisposition.class, "disposition");

        if (Boolean.TRUE.equals(filter.hasApplication())
                && (filter.appliedJobIds() == null || filter.appliedJobIds().isEmpty())) {
            return new PageResponse<>(List.of(), page, size, 0L, 0);
        }

        CriteriaBuilder cb = em.getCriteriaBuilder();

        CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
        Root<Job> countRoot = countQuery.from(Job.class);
        countQuery.select(cb.count(countRoot));
        countQuery.where(buildPredicates(cb, countRoot, userId, filter, workModel, seniority, disposition));
        long total = em.createQuery(countQuery).getSingleResult();
        if (total == 0L) {
            return new PageResponse<>(List.of(), page, size, 0L, 0);
        }

        CriteriaQuery<Job> dataQuery = cb.createQuery(Job.class);
        Root<Job> dataRoot = dataQuery.from(Job.class);
        dataQuery.where(buildPredicates(cb, dataRoot, userId, filter, workModel, seniority, disposition));
        dataQuery.orderBy(cb.desc(dataRoot.get("updatedAt")), cb.desc(dataRoot.get("id")));
        TypedQuery<Job> typed = em.createQuery(dataQuery);
        typed.setFirstResult(page * size);
        typed.setMaxResults(size);
        List<JobBrief> content = typed.getResultList().stream().map(JobCatalog::toBrief).toList();
        int totalPages = (int) ((total + size - 1) / size);
        return new PageResponse<>(content, page, size, total, totalPages);
    }

    @Transactional(readOnly = true)
    public JobDetail getJobDetail(UUID userId, UUID jobId) {
        Job job = jobs.findByUserIdAndId(userId, jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found"));
        return toDetail(job);
    }

    @Transactional(readOnly = true)
    public Optional<JobBrief> findBriefById(UUID userId, UUID jobId) {
        return jobs.findByUserIdAndId(userId, jobId).map(JobCatalog::toBrief);
    }

    @Transactional(readOnly = true)
    public Map<UUID, JobBrief> findBriefsByIds(UUID userId, Collection<UUID> jobIds) {
        if (jobIds == null || jobIds.isEmpty()) {
            return Map.of();
        }
        return jobs.findAllByUserIdAndIdIn(userId, jobIds).stream()
                .map(JobCatalog::toBrief)
                .collect(Collectors.toMap(JobBrief::id, Function.identity()));
    }

    @Transactional
    public JobDetail updateDisposition(
            UUID userId,
            UUID jobId,
            String dispositionValue,
            boolean hasExistingApplication
    ) {
        JobDisposition disposition = parseEnum(dispositionValue, JobDisposition.class, "disposition");
        if (disposition == null) {
            throw new BadRequestException("disposition must not be blank");
        }
        Job job = jobs.findByUserIdAndId(userId, jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found"));
        if (disposition == JobDisposition.SKIPPED && hasExistingApplication) {
            throw new ConflictException("Cannot mark a job with an existing application as SKIPPED");
        }
        job.setDisposition(disposition);
        Map<String, Object> sources = job.getFieldSources() == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(job.getFieldSources());
        sources.put("disposition", Map.of("source", "USER", "recordedAt", Instant.now().toString()));
        job.setFieldSources(sources);
        job = jobs.save(job);
        em.flush();
        return toDetail(job);
    }

    private static Predicate[] buildPredicates(
            CriteriaBuilder cb,
            Root<Job> root,
            UUID userId,
            JobFilter filter,
            WorkModel workModel,
            Seniority seniority,
            JobDisposition disposition
    ) {
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(root.get("userId"), userId));
        if (filter.sourcePlatform() != null) {
            predicates.add(cb.equal(root.get("sourcePlatform"), filter.sourcePlatform()));
        }
        if (workModel != null) {
            predicates.add(cb.equal(root.get("workModel"), workModel));
        }
        if (seniority != null) {
            predicates.add(cb.equal(root.get("seniority"), seniority));
        }
        if (disposition != null) {
            predicates.add(cb.equal(root.get("disposition"), disposition));
        }
        if (filter.search() != null && !filter.search().isBlank()) {
            String pattern = "%" + filter.search().trim().toLowerCase(Locale.ROOT) + "%";
            Predicate companyMatch = cb.like(cb.lower(cb.coalesce(root.get("company"), "")), pattern);
            Predicate titleMatch = cb.like(cb.lower(cb.coalesce(root.get("title"), "")), pattern);
            predicates.add(cb.or(companyMatch, titleMatch));
        }
        if (Boolean.TRUE.equals(filter.hasApplication())) {
            predicates.add(root.get("id").in(filter.appliedJobIds()));
        } else if (Boolean.FALSE.equals(filter.hasApplication())
                && filter.appliedJobIds() != null && !filter.appliedJobIds().isEmpty()) {
            predicates.add(cb.not(root.get("id").in(filter.appliedJobIds())));
        }
        return predicates.toArray(Predicate[]::new);
    }

    private static JobBrief toBrief(Job job) {
        return new JobBrief(
                job.getId(),
                job.getCompany(),
                job.getTitle(),
                job.getSourcePlatform(),
                job.getWorkModel() == null ? WorkModel.UNKNOWN.name() : job.getWorkModel().name(),
                job.getSeniority() == null ? Seniority.UNKNOWN.name() : job.getSeniority().name(),
                job.getLocation(),
                job.getJobUrl(),
                job.getDisposition() == null ? null : job.getDisposition().name(),
                job.getCreatedAt(),
                job.getUpdatedAt()
        );
    }

    private static JobDetail toDetail(Job job) {
        return new JobDetail(
                job.getId(),
                job.getCompany(),
                job.getTitle(),
                job.getLocation(),
                job.getSourcePlatform(),
                job.getExternalId(),
                job.getJobUrl(),
                job.getCanonicalUrl(),
                job.getWorkModel() == null ? WorkModel.UNKNOWN.name() : job.getWorkModel().name(),
                job.getSeniority() == null ? Seniority.UNKNOWN.name() : job.getSeniority().name(),
                job.getEmploymentType(),
                job.getWorkSchedule(),
                job.getPostedOn(),
                job.getPostedAtRelative(),
                job.getDescription(),
                job.getSalary(),
                job.getResponsibilities() == null ? List.of() : List.copyOf(job.getResponsibilities()),
                job.getRequiredQualifications() == null ? List.of() : List.copyOf(job.getRequiredQualifications()),
                job.getPreferredQualifications() == null ? List.of() : List.copyOf(job.getPreferredQualifications()),
                job.getBenefits() == null ? List.of() : List.copyOf(job.getBenefits()),
                job.getDisposition() == null ? null : job.getDisposition().name(),
                job.getFieldSources() == null ? Map.of() : new LinkedHashMap<>(job.getFieldSources()),
                job.getCreatedAt(),
                job.getUpdatedAt()
        );
    }

    private static <E extends Enum<E>> E parseEnum(String value, Class<E> type, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException invalid) {
            throw new BadRequestException("Invalid " + field + ": " + value);
        }
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("Invalid pagination parameters (page >= 0, 1 <= size <= 100)");
        }
    }

    private static String normalizeBlank(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
