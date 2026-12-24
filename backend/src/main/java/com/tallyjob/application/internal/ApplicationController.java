package com.tallyjob.application.internal;

import com.tallyjob.application.ApplicationCatalog;
import com.tallyjob.identity.CurrentUserProvider;
import com.tallyjob.opportunity.JobCatalog;
import com.tallyjob.shared.domain.Platform;
import com.tallyjob.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/applications")
public class ApplicationController {
    public record ChangeStatusRequest(
            @NotBlank String toStatus,
            LocalDate effectiveOn,
            String notes
    ) {}

    public record JobSummaryForApplication(
            UUID id,
            String company,
            String title,
            Platform sourcePlatform,
            String workModel,
            String seniority
    ) {}

    public record ApplicationListItemResponse(
            UUID id,
            UUID jobId,
            String company,
            String title,
            Platform sourcePlatform,
            String workModel,
            String seniority,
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

    public record ApplicationDetailResponse(
            ApplicationCatalog.ApplicationDetail application,
            JobSummaryForApplication job
    ) {}

    private final CurrentUserProvider currentUserProvider;
    private final ApplicationCatalog applications;
    private final JobCatalog jobs;

    public ApplicationController(
            CurrentUserProvider currentUserProvider,
            ApplicationCatalog applications,
            JobCatalog jobs
    ) {
        this.currentUserProvider = currentUserProvider;
        this.applications = applications;
        this.jobs = jobs;
    }

    @GetMapping
    public PageResponse<ApplicationListItemResponse> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Platform applicationPlatform,
            @RequestParam(required = false) String usedResumeExternalRef,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        PageResponse<ApplicationCatalog.ApplicationSummary> result =
                applications.listApplications(userId, status, applicationPlatform, usedResumeExternalRef, page, size);
        List<UUID> jobIds = result.content().stream().map(ApplicationCatalog.ApplicationSummary::jobId).toList();
        Map<UUID, JobCatalog.JobBrief> jobsById = jobs.findBriefsByIds(userId, jobIds);

        List<ApplicationListItemResponse> content = result.content().stream()
                .map(app -> {
                    JobCatalog.JobBrief job = jobsById.get(app.jobId());
                    return new ApplicationListItemResponse(
                            app.id(),
                            app.jobId(),
                            job == null ? null : job.company(),
                            job == null ? null : job.title(),
                            job == null ? null : job.sourcePlatform(),
                            job == null ? null : job.workModel(),
                            job == null ? null : job.seniority(),
                            app.status(),
                            app.applicationPlatform(),
                            app.assistedAiProvider(),
                            app.applicationActor(),
                            app.usedResumeExternalRef(),
                            app.usedResumeId(),
                            app.usedResumeVersionId(),
                            app.appliedOn(),
                            app.salaryExpectation(),
                            app.currency(),
                            app.createdAt(),
                            app.updatedAt()
                    );
                })
                .toList();
        return new PageResponse<>(content, result.page(), result.size(),
                result.totalElements(), result.totalPages());
    }

    @GetMapping("/{applicationId}")
    public ApplicationDetailResponse detail(@PathVariable UUID applicationId) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        ApplicationCatalog.ApplicationDetail detail = applications.getApplicationDetail(userId, applicationId);
        return toDetailResponse(userId, detail);
    }

    @PatchMapping("/{applicationId}/status")
    public ApplicationDetailResponse changeStatus(
            @PathVariable UUID applicationId,
            @Valid @RequestBody ChangeStatusRequest request
    ) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        ApplicationCatalog.ApplicationDetail updated = applications.changeStatus(
                userId, applicationId, request.toStatus(), request.effectiveOn(), request.notes());
        return toDetailResponse(userId, updated);
    }

    private ApplicationDetailResponse toDetailResponse(UUID userId, ApplicationCatalog.ApplicationDetail detail) {
        JobSummaryForApplication jobSummary = jobs.findBriefById(userId, detail.jobId())
                .map(job -> new JobSummaryForApplication(
                        job.id(), job.company(), job.title(),
                        job.sourcePlatform(), job.workModel(), job.seniority()))
                .orElse(null);
        return new ApplicationDetailResponse(detail, jobSummary);
    }
}
