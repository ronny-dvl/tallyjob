package com.tallyjob.reporting;

import com.tallyjob.reporting.internal.ReportingQueryRepository;
import com.tallyjob.shared.web.BadRequestException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public read-only facade for career dashboard and indicator endpoints. */
@Service
public class ReportingService {
    private static final List<String> STATUS_ORDER = List.of(
            "APPLIED", "SCREENING", "ASSESSMENT", "INTERVIEW", "OFFER", "HIRED", "REJECTED", "WITHDRAWN"
    );
    private static final Set<String> ADVANCED_STATUSES = Set.of(
            "SCREENING", "ASSESSMENT", "INTERVIEW", "OFFER", "HIRED"
    );
    private static final Set<String> VALID_REQUIREMENT_TYPES = Set.of(
            "REQUIRED", "PREFERRED", "RELATED"
    );

    public record OverviewReport(
            long totalJobs,
            long totalApplications,
            long pendingReviewItems,
            Map<String, Long> applicationsByStatus,
            long advancedApplications,
            double advancementRate
    ) {}

    public record ResumeMetric(
            String externalRef,
            String label,
            String resumeType,
            long recommendedCount,
            Double averageScore,
            long applicationsCount,
            long advancedApplicationsCount,
            double advancementRate
    ) {}

    public record PlatformMetric(
            String platform,
            long jobsCount,
            long applicationsCount,
            long advancedApplicationsCount,
            double advancementRate
    ) {}

    public record SkillGapMetric(
            String skillName,
            String requirementType,
            long totalGapCount,
            long notDemonstratedCount,
            long partialCount
    ) {}

    private final ReportingQueryRepository queries;

    public ReportingService(ReportingQueryRepository queries) {
        this.queries = queries;
    }

    @Transactional(readOnly = true)
    public OverviewReport getOverview(UUID userId, LocalDate from, LocalDate to) {
        validateDateRange(from, to);
        long totalJobs = queries.countJobs(userId, from, to);
        Map<String, Long> rawByStatus = queries.countApplicationsByStatus(userId, from, to);
        long pendingReviewItems = queries.countPendingReviewItems(userId);

        Map<String, Long> orderedByStatus = new LinkedHashMap<>();
        long totalApplications = 0L;
        long advancedApplications = 0L;
        for (String status : STATUS_ORDER) {
            Long count = rawByStatus.get(status);
            if (count != null && count > 0L) {
                orderedByStatus.put(status, count);
                totalApplications += count;
                if (ADVANCED_STATUSES.contains(status)) {
                    advancedApplications += count;
                }
            }
        }
        return new OverviewReport(
                totalJobs,
                totalApplications,
                pendingReviewItems,
                orderedByStatus,
                advancedApplications,
                rate(advancedApplications, totalApplications)
        );
    }

    @Transactional(readOnly = true)
    public List<ResumeMetric> getResumeMetrics(UUID userId, LocalDate from, LocalDate to) {
        validateDateRange(from, to);
        Map<String, ReportingQueryRepository.ResumeMetadataRow> metadata = queries.findResumeMetadata(userId);
        Map<String, Long> recommended = queries.countRecommendedByResume(userId, from, to);
        Map<String, BigDecimal> averages = queries.averageScoreByResume(userId, from, to);
        Map<String, ReportingQueryRepository.ApplicationCountRow> appCounts =
                queries.countApplicationsByResume(userId, from, to);

        Set<String> allRefs = new TreeSet<>();
        allRefs.addAll(metadata.keySet());
        allRefs.addAll(recommended.keySet());
        allRefs.addAll(averages.keySet());
        allRefs.addAll(appCounts.keySet());

        List<ResumeMetric> result = new ArrayList<>(allRefs.size());
        for (String ref : allRefs) {
            ReportingQueryRepository.ResumeMetadataRow meta = metadata.get(ref);
            long recCount = recommended.getOrDefault(ref, 0L);
            BigDecimal rawAvg = averages.get(ref);
            Double avgScore = rawAvg == null ? null : round2(rawAvg);
            ReportingQueryRepository.ApplicationCountRow appRow = appCounts.get(ref);
            long apps = appRow == null ? 0L : appRow.totalCount();
            long adv = appRow == null ? 0L : appRow.advancedCount();
            result.add(new ResumeMetric(
                    ref,
                    meta == null ? null : meta.label(),
                    meta == null ? null : meta.resumeType(),
                    recCount,
                    avgScore,
                    apps,
                    adv,
                    rate(adv, apps)
            ));
        }
        result.sort(Comparator.comparingLong(ResumeMetric::applicationsCount).reversed()
                .thenComparing(Comparator.comparingLong(ResumeMetric::recommendedCount).reversed())
                .thenComparing(ResumeMetric::externalRef));
        return result;
    }

    @Transactional(readOnly = true)
    public List<PlatformMetric> getPlatformMetrics(UUID userId, LocalDate from, LocalDate to) {
        validateDateRange(from, to);
        Map<String, Long> jobCounts = queries.countJobsByPlatform(userId, from, to);
        Map<String, ReportingQueryRepository.ApplicationCountRow> appCounts =
                queries.countApplicationsByPlatform(userId, from, to);

        Set<String> allPlatforms = new TreeSet<>();
        allPlatforms.addAll(jobCounts.keySet());
        allPlatforms.addAll(appCounts.keySet());

        List<PlatformMetric> result = new ArrayList<>(allPlatforms.size());
        for (String platform : allPlatforms) {
            long jobs = jobCounts.getOrDefault(platform, 0L);
            ReportingQueryRepository.ApplicationCountRow appRow = appCounts.get(platform);
            long apps = appRow == null ? 0L : appRow.totalCount();
            long adv = appRow == null ? 0L : appRow.advancedCount();
            result.add(new PlatformMetric(platform, jobs, apps, adv, rate(adv, apps)));
        }
        result.sort(Comparator.comparingLong(PlatformMetric::applicationsCount).reversed()
                .thenComparing(Comparator.comparingLong(PlatformMetric::jobsCount).reversed())
                .thenComparing(PlatformMetric::platform));
        return result;
    }

    @Transactional(readOnly = true)
    public List<SkillGapMetric> getSkillGaps(
            UUID userId,
            Integer limit,
            String requirementType,
            LocalDate from,
            LocalDate to
    ) {
        validateDateRange(from, to);
        int effectiveLimit = limit == null ? 15 : limit;
        if (effectiveLimit < 1 || effectiveLimit > 50) {
            throw new BadRequestException("limit must be between 1 and 50");
        }
        String normalizedType = null;
        if (requirementType != null && !requirementType.isBlank()) {
            normalizedType = requirementType.trim();
            if (!VALID_REQUIREMENT_TYPES.contains(normalizedType)) {
                throw new BadRequestException("Invalid requirementType: " + requirementType);
            }
        }
        return queries.findSkillGaps(userId, normalizedType, from, to, effectiveLimit)
                .stream()
                .map(row -> new SkillGapMetric(
                        row.skillName(),
                        row.requirementType(),
                        row.totalGapCount(),
                        row.notDemonstratedCount(),
                        row.partialCount()
                ))
                .toList();
    }

    private static void validateDateRange(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new BadRequestException("from date must not be after to date");
        }
    }

    private static double rate(long numerator, long denominator) {
        if (denominator == 0L) {
            return 0.0;
        }
        return BigDecimal.valueOf(numerator)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP)
                .doubleValue();
    }

    private static double round2(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
