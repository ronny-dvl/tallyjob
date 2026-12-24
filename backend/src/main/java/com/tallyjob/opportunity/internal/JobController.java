package com.tallyjob.opportunity.internal;

import com.tallyjob.analysis.AnalysisCatalog;
import com.tallyjob.application.ApplicationCatalog;
import com.tallyjob.identity.CurrentUserProvider;
import com.tallyjob.opportunity.JobCatalog;
import com.tallyjob.shared.domain.Platform;
import com.tallyjob.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/jobs")
public class JobController {
    public record UpdateDispositionRequest(@NotBlank String disposition) {}

    public record JobListItemResponse(
            UUID id,
            String company,
            String title,
            Platform sourcePlatform,
            String workModel,
            String seniority,
            String location,
            String jobUrl,
            String disposition,
            UUID applicationId,
            String applicationStatus,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record JobDetailResponse(
            JobCatalog.JobDetail job,
            List<AnalysisCatalog.JobAnalysisView> analyses,
            ApplicationCatalog.ApplicationSummary application
    ) {}

    private final CurrentUserProvider currentUserProvider;
    private final JobCatalog jobs;
    private final ApplicationCatalog applications;
    private final AnalysisCatalog analyses;

    public JobController(
            CurrentUserProvider currentUserProvider,
            JobCatalog jobs,
            ApplicationCatalog applications,
            AnalysisCatalog analyses
    ) {
        this.currentUserProvider = currentUserProvider;
        this.jobs = jobs;
        this.applications = applications;
        this.analyses = analyses;
    }

    @GetMapping
    public PageResponse<JobListItemResponse> list(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Platform sourcePlatform,
            @RequestParam(required = false) String workModel,
            @RequestParam(required = false) String seniority,
            @RequestParam(required = false) String disposition,
            @RequestParam(required = false) Boolean hasApplication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        Set<UUID> appliedJobIds = hasApplication != null ? applications.findJobIdsForUser(userId) : null;
        JobCatalog.JobFilter filter = new JobCatalog.JobFilter(
                search, sourcePlatform, workModel, seniority, disposition, hasApplication, appliedJobIds);
        PageResponse<JobCatalog.JobBrief> result = jobs.listJobs(userId, filter, page, size);
        List<UUID> jobIds = result.content().stream().map(JobCatalog.JobBrief::id).toList();
        Map<UUID, ApplicationCatalog.ApplicationSummary> appsByJobId =
                applications.findSummariesByJobIds(userId, jobIds);

        List<JobListItemResponse> content = result.content().stream()
                .map(job -> {
                    ApplicationCatalog.ApplicationSummary app = appsByJobId.get(job.id());
                    return new JobListItemResponse(
                            job.id(),
                            job.company(),
                            job.title(),
                            job.sourcePlatform(),
                            job.workModel(),
                            job.seniority(),
                            job.location(),
                            job.jobUrl(),
                            job.disposition(),
                            app == null ? null : app.id(),
                            app == null ? null : app.status(),
                            job.createdAt(),
                            job.updatedAt()
                    );
                })
                .toList();
        return new PageResponse<>(content, result.page(), result.size(),
                result.totalElements(), result.totalPages());
    }

    @GetMapping("/{jobId}")
    public JobDetailResponse detail(@PathVariable UUID jobId) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        JobCatalog.JobDetail detail = jobs.getJobDetail(userId, jobId);
        List<AnalysisCatalog.JobAnalysisView> jobAnalyses = analyses.listByJobId(userId, jobId);
        ApplicationCatalog.ApplicationSummary application =
                applications.findSummaryByJobId(userId, jobId).orElse(null);
        return new JobDetailResponse(detail, jobAnalyses, application);
    }

    @PatchMapping("/{jobId}/disposition")
    public JobCatalog.JobDetail updateDisposition(
            @PathVariable UUID jobId,
            @Valid @RequestBody UpdateDispositionRequest request
    ) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        boolean hasApplication = applications.existsForJob(userId, jobId);
        return jobs.updateDisposition(userId, jobId, request.disposition(), hasApplication);
    }
}
