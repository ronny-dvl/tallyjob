package com.tallyjob.application;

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
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Public facade for owner-scoped application upsert and append-only import history recording. */
@Service
public class ApplicationCatalog {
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
}
