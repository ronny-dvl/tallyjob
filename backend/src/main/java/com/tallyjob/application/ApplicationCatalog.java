package com.tallyjob.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tallyjob.application.internal.Application;
import com.tallyjob.application.internal.ApplicationFieldMerger;
import com.tallyjob.application.internal.ApplicationHistory;
import com.tallyjob.application.internal.ApplicationHistoryRepository;
import com.tallyjob.application.internal.ApplicationRepository;
import com.tallyjob.application.internal.ApplicationStatus;
import com.tallyjob.application.internal.HistoryEventType;
import com.tallyjob.application.internal.HistoryRecordedBy;
import com.tallyjob.shared.domain.Platform;
import com.tallyjob.shared.web.BadRequestException;
import com.tallyjob.shared.web.PageResponse;
import com.tallyjob.shared.web.ResourceNotFoundException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public facade for owner-scoped application upsert, querying, status transitions, and history. */
@Service
public class ApplicationCatalog {
    private static final int MAX_PAGE_SIZE = 100;

    public record ApplicationImportData(
            Platform applicationPlatform,
            String externalApplicationId,
            String applicationUrl,
            String assistedAiProvider,
            String applicationActor,
            String usedResumeExternalRef,
            UUID usedResumeId,
            UUID usedResumeVersionId,
            LocalDate appliedOn,
            String confirmationEvidence,
            Long salaryExpectation,
            String currency
    ) {}

    public record UpsertResult(
            UUID applicationId,
            boolean created,
            boolean conflict,
            String statusBefore,
            String statusAfter,
            LocalDate effectiveOn,
            ObjectNode changes
    ) {}

    public record ApplicationSummary(
            UUID id,
            UUID jobId,
            String status,
            Platform applicationPlatform,
            String assistedAiProvider,
            String applicationActor,
            String usedResumeExternalRef,
            UUID usedResumeId,
            UUID usedResumeVersionId,
            LocalDate appliedOn,
            Long salaryExpectation,
            String currency,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record ApplicationHistoryView(
            UUID id,
            String eventType,
            String fromStatus,
            String toStatus,
            LocalDate effectiveOn,
            String recordedBy,
            UUID importItemId,
            JsonNode changes,
            Instant createdAt
    ) {}

    public record ApplicationDetail(
            UUID id,
            UUID jobId,
            String status,
            Platform applicationPlatform,
            String externalApplicationId,
            String applicationUrl,
            String assistedAiProvider,
            String applicationActor,
            String usedResumeExternalRef,
            UUID usedResumeId,
            UUID usedResumeVersionId,
            LocalDate appliedOn,
            boolean confirmedByUser,
            boolean simulated,
            String confirmationEvidence,
            Long salaryExpectation,
            String currency,
            Map<String, Object> fieldSources,
            Instant createdAt,
            Instant updatedAt,
            List<ApplicationHistoryView> history
    ) {}

    private final ApplicationRepository applications;
    private final ApplicationHistoryRepository history;
    private final EntityManager em;

    public ApplicationCatalog(
            ApplicationRepository applications,
            ApplicationHistoryRepository history,
            EntityManager em
    ) {
        this.applications = applications;
        this.history = history;
        this.em = em;
    }

    public boolean existsForJob(UUID userId, UUID jobId) {
        return applications.findByUserIdAndJobId(userId, jobId).isPresent();
    }

    @Transactional(readOnly = true)
    public Set<UUID> findJobIdsForUser(UUID userId) {
        return new HashSet<>(applications.findAllJobIdsByUserId(userId));
    }

    @Transactional(readOnly = true)
    public Optional<ApplicationSummary> findSummaryByJobId(UUID userId, UUID jobId) {
        return applications.findByUserIdAndJobId(userId, jobId).map(ApplicationCatalog::toSummary);
    }

    @Transactional(readOnly = true)
    public Map<UUID, ApplicationSummary> findSummariesByJobIds(UUID userId, Collection<UUID> jobIds) {
        if (jobIds == null || jobIds.isEmpty()) {
            return Map.of();
        }
        return applications.findAllByUserIdAndJobIdIn(userId, jobIds).stream()
                .map(ApplicationCatalog::toSummary)
                .collect(Collectors.toMap(ApplicationSummary::jobId, Function.identity()));
    }

    @Transactional(readOnly = true)
    public PageResponse<ApplicationSummary> listApplications(
            UUID userId,
            String statusValue,
            Platform applicationPlatform,
            String usedResumeExternalRef,
            int page,
            int size
    ) {
        validatePage(page, size);
        ApplicationStatus status = parseStatus(statusValue, false);
        String resumeRef = normalizeBlank(usedResumeExternalRef);

        CriteriaBuilder cb = em.getCriteriaBuilder();

        CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
        Root<Application> countRoot = countQuery.from(Application.class);
        countQuery.select(cb.count(countRoot));
        countQuery.where(buildPredicates(cb, countRoot, userId, status, applicationPlatform, resumeRef));
        long total = em.createQuery(countQuery).getSingleResult();
        if (total == 0L) {
            return new PageResponse<>(List.of(), page, size, 0L, 0);
        }

        CriteriaQuery<Application> dataQuery = cb.createQuery(Application.class);
        Root<Application> dataRoot = dataQuery.from(Application.class);
        dataQuery.where(buildPredicates(cb, dataRoot, userId, status, applicationPlatform, resumeRef));
        dataQuery.orderBy(cb.desc(dataRoot.get("updatedAt")), cb.desc(dataRoot.get("id")));
        TypedQuery<Application> typed = em.createQuery(dataQuery);
        typed.setFirstResult(page * size);
        typed.setMaxResults(size);
        List<ApplicationSummary> content = typed.getResultList().stream().map(ApplicationCatalog::toSummary).toList();
        int totalPages = (int) ((total + size - 1) / size);
        return new PageResponse<>(content, page, size, total, totalPages);
    }

    @Transactional(readOnly = true)
    public ApplicationDetail getApplicationDetail(UUID userId, UUID applicationId) {
        Application app = applications.findByUserIdAndId(userId, applicationId)
                .orElseThrow(() -> new ResourceNotFoundException("Application not found"));
        return toDetail(app, loadHistory(userId, applicationId));
    }

    @Transactional
    public ApplicationDetail changeStatus(
            UUID userId,
            UUID applicationId,
            String toStatus,
            LocalDate effectiveOn,
            String notes
    ) {
        ApplicationStatus target = parseStatus(toStatus, true);
        Application app = applications.findByUserIdAndId(userId, applicationId)
                .orElseThrow(() -> new ResourceNotFoundException("Application not found"));
        if (app.getStatus() == target) {
            return toDetail(app, loadHistory(userId, applicationId));
        }

        ApplicationStatus previous = app.getStatus();
        app.setStatus(target);
        Map<String, Object> sources = app.getFieldSources() == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(app.getFieldSources());
        sources.put("status", Map.of("source", "USER", "recordedAt", Instant.now().toString()));
        app.setFieldSources(sources);
        app = applications.save(app);
        em.flush();

        ObjectNode changes = JsonNodeFactory.instance.objectNode();
        changes.put("fromStatus", previous.name());
        changes.put("toStatus", target.name());
        String trimmedNotes = normalizeBlank(notes);
        if (trimmedNotes != null) {
            changes.put("notes", trimmedNotes);
        }

        ApplicationHistory event = new ApplicationHistory(
                userId,
                app.getId(),
                HistoryEventType.STATUS_CHANGED,
                previous,
                target,
                effectiveOn != null ? effectiveOn : LocalDate.now(),
                HistoryRecordedBy.USER,
                null,
                changes
        );
        history.save(event);
        em.flush();
        return toDetail(app, loadHistory(userId, applicationId));
    }

    public UpsertResult upsertForImport(UUID userId, UUID jobId, UUID importItemId, ApplicationImportData data) {
        Optional<Application> found = applications.findByUserIdAndJobId(userId, jobId);
        Instant now = Instant.now();
        if (found.isEmpty()) {
            Application created = new Application(userId, jobId, true, false);
            var outcome = ApplicationFieldMerger.applyToNew(created, data, importItemId, now);
            created = applications.save(created);
            em.flush();
            return new UpsertResult(
                    created.getId(),
                    true,
                    false,
                    null,
                    created.getStatus().name(),
                    created.getAppliedOn(),
                    outcome.changes()
            );
        }
        Application existing = found.get();
        String currentStatus = existing.getStatus().name();
        var outcome = ApplicationFieldMerger.mergeIntoExisting(existing, data, importItemId, now);
        if (outcome.conflict()) {
            return new UpsertResult(null, false, true, currentStatus, currentStatus, null, null);
        }
        existing = applications.save(existing);
        em.flush();
        LocalDate effectiveOn = data.appliedOn() != null ? data.appliedOn() : existing.getAppliedOn();
        return new UpsertResult(
                existing.getId(),
                false,
                false,
                currentStatus,
                existing.getStatus().name(),
                effectiveOn,
                outcome.changes()
        );
    }

    public void recordImportHistory(
            UUID userId,
            UUID applicationId,
            UUID importItemId,
            boolean created,
            String fromStatus,
            String toStatus,
            LocalDate effectiveOn,
            ObjectNode changes
    ) {
        HistoryEventType eventType = created ? HistoryEventType.CREATED : HistoryEventType.DATA_UPDATED;
        ApplicationStatus parsedFrom = created ? null : ApplicationStatus.valueOf(fromStatus);
        ApplicationStatus parsedTo = ApplicationStatus.valueOf(toStatus);
        ApplicationHistory event = new ApplicationHistory(
                userId,
                applicationId,
                eventType,
                parsedFrom,
                parsedTo,
                effectiveOn,
                HistoryRecordedBy.IMPORT,
                importItemId,
                changes
        );
        history.save(event);
        em.flush();
    }

    private List<ApplicationHistoryView> loadHistory(UUID userId, UUID applicationId) {
        return history.findAllByUserIdAndApplicationIdOrderByCreatedAtAscIdAsc(userId, applicationId)
                .stream()
                .map(ApplicationCatalog::toHistoryView)
                .toList();
    }

    private static Predicate[] buildPredicates(
            CriteriaBuilder cb,
            Root<Application> root,
            UUID userId,
            ApplicationStatus status,
            Platform platform,
            String resumeRef
    ) {
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.equal(root.get("userId"), userId));
        if (status != null) {
            predicates.add(cb.equal(root.get("status"), status));
        }
        if (platform != null) {
            predicates.add(cb.equal(root.get("applicationPlatform"), platform));
        }
        if (resumeRef != null) {
            predicates.add(cb.equal(root.get("usedResumeExternalRef"), resumeRef));
        }
        return predicates.toArray(Predicate[]::new);
    }

    private static ApplicationSummary toSummary(Application app) {
        return new ApplicationSummary(
                app.getId(),
                app.getJobId(),
                app.getStatus().name(),
                app.getApplicationPlatform(),
                app.getAssistedAiProvider().name(),
                app.getApplicationActor() == null ? null : app.getApplicationActor().name(),
                app.getUsedResumeExternalRef(),
                app.getUsedResumeId(),
                app.getUsedResumeVersionId(),
                app.getAppliedOn(),
                app.getSalaryExpectation(),
                app.getCurrency(),
                app.getCreatedAt(),
                app.getUpdatedAt()
        );
    }

    private static ApplicationDetail toDetail(Application app, List<ApplicationHistoryView> events) {
        return new ApplicationDetail(
                app.getId(),
                app.getJobId(),
                app.getStatus().name(),
                app.getApplicationPlatform(),
                app.getExternalApplicationId(),
                app.getApplicationUrl(),
                app.getAssistedAiProvider().name(),
                app.getApplicationActor() == null ? null : app.getApplicationActor().name(),
                app.getUsedResumeExternalRef(),
                app.getUsedResumeId(),
                app.getUsedResumeVersionId(),
                app.getAppliedOn(),
                app.isConfirmedByUser(),
                app.isSimulated(),
                app.getConfirmationEvidence(),
                app.getSalaryExpectation(),
                app.getCurrency(),
                app.getFieldSources() == null ? Map.of() : new LinkedHashMap<>(app.getFieldSources()),
                app.getCreatedAt(),
                app.getUpdatedAt(),
                events
        );
    }

    private static ApplicationHistoryView toHistoryView(ApplicationHistory event) {
        return new ApplicationHistoryView(
                event.getId(),
                event.getEventType().name(),
                event.getFromStatus() == null ? null : event.getFromStatus().name(),
                event.getToStatus().name(),
                event.getEffectiveOn(),
                event.getRecordedBy().name(),
                event.getImportItemId(),
                event.getChanges(),
                event.getCreatedAt()
        );
    }

    private static ApplicationStatus parseStatus(String value, boolean required) {
        if (value == null || value.isBlank()) {
            if (required) {
                throw new BadRequestException("toStatus must not be blank");
            }
            return null;
        }
        try {
            return ApplicationStatus.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            throw new BadRequestException("Invalid application status: " + value);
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
