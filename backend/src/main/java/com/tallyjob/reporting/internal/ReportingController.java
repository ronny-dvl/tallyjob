package com.tallyjob.reporting.internal;

import com.tallyjob.identity.CurrentUserProvider;
import com.tallyjob.reporting.ReportingService;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reporting")
public class ReportingController {
    private final CurrentUserProvider currentUserProvider;
    private final ReportingService reporting;

    public ReportingController(CurrentUserProvider currentUserProvider, ReportingService reporting) {
        this.currentUserProvider = currentUserProvider;
        this.reporting = reporting;
    }

    @GetMapping("/overview")
    public ReportingService.OverviewReport overview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        return reporting.getOverview(userId, from, to);
    }

    @GetMapping("/resumes")
    public List<ReportingService.ResumeMetric> resumes(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        return reporting.getResumeMetrics(userId, from, to);
    }

    @GetMapping("/platforms")
    public List<ReportingService.PlatformMetric> platforms(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        return reporting.getPlatformMetrics(userId, from, to);
    }

    @GetMapping("/skill-gaps")
    public List<ReportingService.SkillGapMetric> skillGaps(
            @RequestParam(defaultValue = "15") Integer limit,
            @RequestParam(required = false) String requirementType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        return reporting.getSkillGaps(userId, limit, requirementType, from, to);
    }
}
