package com.tallyjob.imports.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.tallyjob.analysis.AnalysisCatalog;
import com.tallyjob.application.ApplicationCatalog;
import com.tallyjob.curriculum.CurriculumCatalog;
import com.tallyjob.opportunity.JobCatalog;
import com.tallyjob.shared.domain.Platform;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** Maps validated ChatGPT v1 and Muse v1 JSON payloads to module public import DTOs. */
public final class ImportPayloadMapper {
    private static final int MAX_RESUME_REF_BYTES = 128;
    private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);

    public record MappedReview(String code, String path) {}

    public record ExtractedFields(
            JobCatalog.JobImportData jobData,
            boolean isApplied,
            String usedResumeExternalRef,
            String recommendedResumeExternalRef,
            ApplicationCatalog.ApplicationImportData applicationTemplate,
            AnalysisCatalog.AnalysisImportData analysisTemplate,
            MappedReview review
    ) {
        public boolean requiresReview() {
            return review != null;
        }
    }

    private ImportPayloadMapper() {}

    public static ExtractedFields extract(ContractType type, JsonNode payload) {
        return switch (type) {
            case CHATGPT_INDIVIDUAL -> extractChatGpt(payload);
            case MUSE_OPERATIONAL -> extractMuse(payload);
            case UNKNOWN, LEGACY -> new ExtractedFields(
                    null, false, null, null, null, null,
                    new MappedReview("UNSUPPORTED_CONTRACT_TYPE", "$")
            );
        };
    }

    public static ApplicationCatalog.ApplicationImportData withResolvedResume(
            ApplicationCatalog.ApplicationImportData template,
            CurriculumCatalog.ResolvedResume resolved
    ) {
        return new ApplicationCatalog.ApplicationImportData(
                template.applicationPlatform(),
                template.externalApplicationId(),
                template.applicationUrl(),
                template.assistedAiProvider(),
                template.applicationActor(),
                template.usedResumeExternalRef(),
                resolved.resumeId(),
                resolved.resumeVersionId(),
                template.appliedOn(),
                template.confirmationEvidence(),
                template.salaryExpectation(),
                template.currency()
        );
    }

    public static AnalysisCatalog.AnalysisImportData withResolvedResume(
            AnalysisCatalog.AnalysisImportData template,
            CurriculumCatalog.ResolvedResume resolved
    ) {
        return new AnalysisCatalog.AnalysisImportData(
                template.aiProvider(),
                template.aiModel(),
                template.analyzedAtRaw(),
                template.recommendedResumeExternalRef(),
                resolved.resumeId(),
                resolved.resumeVersionId(),
                template.recommendedScore(),
                template.recommendApplication(),
                template.applicationPriority(),
                template.details()
        );
    }

    private static ExtractedFields extractChatGpt(JsonNode root) {
        JsonNode metadata = root.path("metadata");
        JsonNode job = root.path("job");
        JsonNode analysis = root.path("analysis");
        JsonNode application = root.path("application");

        String declaredStatus = text(application.path("status"));
        boolean isApplied = "APPLIED".equals(declaredStatus);

        String usedResumeRef = isApplied ? normalizeBlank(text(application.path("usedResumeId"))) : null;
        if (exceedsResumeRefLimit(usedResumeRef)) {
            return reviewOnly("RESUME_REF_LIMIT", "$.application.usedResumeId");
        }
        String recommendedResumeRef = normalizeBlank(text(analysis.path("recommendedResumeId")));
        if (exceedsResumeRefLimit(recommendedResumeRef)) {
            return reviewOnly("RESUME_REF_LIMIT", "$.analysis.recommendedResumeId");
        }

        JobCatalog.JobImportData jobData = new JobCatalog.JobImportData(
                parsePlatform(text(job.path("source"))),
                text(job.path("externalId")),
                text(job.path("jobUrl")),
                text(job.path("company")),
                text(job.path("title")),
                text(job.path("location")),
                text(job.path("workModel")),
                text(job.path("seniority")),
                text(job.path("employmentType")),
                text(job.path("workSchedule")),
                parseDate(text(job.path("postedAt"))),
                text(job.path("postedAtRelative")),
                text(job.path("description")),
                nullableJson(job.path("salary")),
                stringList(job.path("responsibilities")),
                stringList(job.path("requiredQualifications")),
                stringList(job.path("preferredQualifications")),
                stringList(job.path("benefits"))
        );

        String aiProvider = text(metadata.path("aiProvider"));
        ApplicationCatalog.ApplicationImportData appTemplate = isApplied
                ? new ApplicationCatalog.ApplicationImportData(
                        parsePlatform(text(job.path("applicationPlatform"))),
                        text(job.path("externalApplicationId")),
                        text(job.path("applicationUrl")),
                        aiProvider,
                        null, // NEVER presume application_actor from ChatGPT imports
                        usedResumeRef,
                        null,
                        null,
                        parseDate(text(application.path("appliedAt"))),
                        null,
                        null,
                        null
                )
                : null;

        Short recommendedScore = extractRecommendedScore(analysis, recommendedResumeRef);
        JsonNode recommendNode = analysis.path("recommendApplication");
        Boolean recommendApplication = recommendNode.isBoolean() ? recommendNode.booleanValue() : null;

        AnalysisCatalog.AnalysisImportData analysisTemplate = new AnalysisCatalog.AnalysisImportData(
                aiProvider,
                text(metadata.path("aiModel")),
                text(metadata.path("analyzedAt")),
                recommendedResumeRef,
                null,
                null,
                recommendedScore,
                recommendApplication,
                text(analysis.path("applicationPriority")),
                analysis.deepCopy()
        );

        return new ExtractedFields(
                jobData,
                isApplied,
                usedResumeRef,
                recommendedResumeRef,
                appTemplate,
                analysisTemplate,
                null
        );
    }

    private static ExtractedFields extractMuse(JsonNode record) {
        String usedResumeRef = normalizeBlank(text(record.path("usedResumeId")));
        if (exceedsResumeRefLimit(usedResumeRef)) {
            return reviewOnly("RESUME_REF_LIMIT", "$.usedResumeId");
        }

        Long salaryExpectation = null;
        JsonNode salaryNode = record.path("salaryExpectation");
        if (!salaryNode.isMissingNode() && !salaryNode.isNull()) {
            if (!salaryNode.isIntegralNumber()) {
                return reviewOnly("SALARY_EXPECTATION_OUT_OF_RANGE", "$.salaryExpectation");
            }
            BigInteger value = salaryNode.bigIntegerValue();
            if (value.signum() < 0 || value.compareTo(MAX_LONG) > 0) {
                return reviewOnly("SALARY_EXPECTATION_OUT_OF_RANGE", "$.salaryExpectation");
            }
            salaryExpectation = value.longValueExact();
        }

        JobCatalog.JobImportData jobData = new JobCatalog.JobImportData(
                parsePlatform(text(record.path("source"))),
                text(record.path("externalId")),
                text(record.path("jobUrl")),
                text(record.path("company")),
                text(record.path("title")),
                text(record.path("location")),
                text(record.path("workModel")),
                text(record.path("seniority")),
                text(record.path("employmentType")),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );

        ApplicationCatalog.ApplicationImportData appTemplate = new ApplicationCatalog.ApplicationImportData(
                parsePlatform(text(record.path("applicationPlatform"))),
                null,
                null,
                "MUSE",
                text(record.path("applicationActor")),
                usedResumeRef,
                null,
                null,
                parseDate(text(record.path("appliedAt"))),
                text(record.path("confirmationEvidence")),
                salaryExpectation,
                text(record.path("currency"))
        );

        return new ExtractedFields(
                jobData,
                true,
                usedResumeRef,
                null,
                appTemplate,
                null,
                null
        );
    }

    private static Short extractRecommendedScore(JsonNode analysis, String recommendedResumeRef) {
        if (recommendedResumeRef == null) {
            return null;
        }
        JsonNode scores = analysis.path("resumeScores");
        if (!scores.isArray()) {
            return null;
        }
        for (JsonNode entry : scores) {
            if (recommendedResumeRef.equals(text(entry.path("resumeId")))) {
                JsonNode scoreNode = entry.path("score");
                if (scoreNode.isIntegralNumber()) {
                    BigInteger value = scoreNode.bigIntegerValue();
                    if (value.compareTo(BigInteger.ZERO) >= 0 && value.compareTo(BigInteger.valueOf(100)) <= 0) {
                        return value.shortValueExact();
                    }
                }
                return null;
            }
        }
        return null;
    }

    private static ExtractedFields reviewOnly(String code, String path) {
        return new ExtractedFields(null, false, null, null, null, null, new MappedReview(code, path));
    }

    private static boolean exceedsResumeRefLimit(String value) {
        return value != null && value.getBytes(StandardCharsets.UTF_8).length > MAX_RESUME_REF_BYTES;
    }

    private static Platform parsePlatform(String value) {
        if (value == null || value.isBlank()) {
            return Platform.UNKNOWN;
        }
        try {
            return Platform.valueOf(value);
        } catch (IllegalArgumentException unknown) {
            return Platform.UNKNOWN;
        }
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    private static JsonNode nullableJson(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull() ? null : node.deepCopy();
    }

    private static List<String> stringList(JsonNode node) {
        if (node == null || !node.isArray() || node.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>(node.size());
        for (JsonNode element : node) {
            if (element.isTextual()) {
                out.add(element.textValue());
            }
        }
        return out;
    }

    private static String text(JsonNode node) {
        return node != null && node.isTextual() ? node.textValue() : null;
    }

    private static String normalizeBlank(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
