package com.tallyjob.opportunity.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.tallyjob.opportunity.JobCatalog;
import com.tallyjob.shared.domain.Platform;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Pure field merge and provenance rules for {@link Job}. */
public final class JobFieldMerger {
    private JobFieldMerger() {}

    public static boolean merge(
            Job job,
            JobCatalog.JobImportData data,
            String normalizedExternalId,
            String canonicalUrl,
            UUID importItemId,
            Instant now
    ) {
        Map<String, Object> sources = copySources(job.getFieldSources());
        Map<String, Object> provenance = importProvenance(importItemId, now);
        boolean changed = false;

        if (!isUserProtected(sources, "sourcePlatform")) {
            Platform incoming = data.sourcePlatform() == null ? Platform.UNKNOWN : data.sourcePlatform();
            if ((job.getSourcePlatform() == null || job.getSourcePlatform() == Platform.UNKNOWN)
                    && incoming != Platform.UNKNOWN) {
                job.setSourcePlatform(incoming);
                sources.put("sourcePlatform", provenance);
                changed = true;
            }
        }

        changed |= mergeString(sources, "company", job.getCompany(), data.company(), job::setCompany, provenance);
        changed |= mergeString(sources, "title", job.getTitle(), data.title(), job::setTitle, provenance);
        changed |= mergeString(sources, "location", job.getLocation(), data.location(), job::setLocation, provenance);
        changed |= mergeString(sources, "externalId", job.getExternalId(), normalizedExternalId, job::setExternalId, provenance);
        changed |= mergeString(sources, "jobUrl", job.getJobUrl(), data.jobUrl(), job::setJobUrl, provenance);
        changed |= mergeString(sources, "canonicalUrl", job.getCanonicalUrl(), canonicalUrl, job::setCanonicalUrl, provenance);
        changed |= mergeString(sources, "employmentType", job.getEmploymentType(), data.employmentType(), job::setEmploymentType, provenance);
        changed |= mergeString(sources, "workSchedule", job.getWorkSchedule(), data.workSchedule(), job::setWorkSchedule, provenance);
        changed |= mergeString(sources, "postedAtRelative", job.getPostedAtRelative(), data.postedAtRelative(), job::setPostedAtRelative, provenance);
        changed |= mergeString(sources, "description", job.getDescription(), data.description(), job::setDescription, provenance);

        if (!isUserProtected(sources, "workModel")) {
            WorkModel incoming = parseWorkModel(data.workModel());
            if ((job.getWorkModel() == null || job.getWorkModel() == WorkModel.UNKNOWN) && incoming != WorkModel.UNKNOWN) {
                job.setWorkModel(incoming);
                sources.put("workModel", provenance);
                changed = true;
            }
        }

        if (!isUserProtected(sources, "seniority")) {
            Seniority incoming = parseSeniority(data.seniority());
            if ((job.getSeniority() == null || job.getSeniority() == Seniority.UNKNOWN) && incoming != Seniority.UNKNOWN) {
                job.setSeniority(incoming);
                sources.put("seniority", provenance);
                changed = true;
            }
        }

        if (!isUserProtected(sources, "postedOn")) {
            LocalDate incoming = data.postedOn();
            if (job.getPostedOn() == null && incoming != null) {
                job.setPostedOn(incoming);
                sources.put("postedOn", provenance);
                changed = true;
            }
        }

        if (!isUserProtected(sources, "salary")) {
            JsonNode incoming = data.salary();
            if ((job.getSalary() == null || job.getSalary().isNull() || job.getSalary().isMissingNode())
                    && incoming != null && !incoming.isNull() && !incoming.isMissingNode()) {
                job.setSalary(incoming.deepCopy());
                sources.put("salary", provenance);
                changed = true;
            }
        }

        changed |= mergeList(sources, "responsibilities", job.getResponsibilities(), data.responsibilities(),
                job::setResponsibilities, provenance);
        changed |= mergeList(sources, "requiredQualifications", job.getRequiredQualifications(), data.requiredQualifications(),
                job::setRequiredQualifications, provenance);
        changed |= mergeList(sources, "preferredQualifications", job.getPreferredQualifications(), data.preferredQualifications(),
                job::setPreferredQualifications, provenance);
        changed |= mergeList(sources, "benefits", job.getBenefits(), data.benefits(),
                job::setBenefits, provenance);

        if (changed) {
            job.setFieldSources(sources);
        }
        return changed;
    }

    public static boolean applySkippedDisposition(Job job, UUID importItemId, Instant now) {
        Map<String, Object> sources = copySources(job.getFieldSources());
        if (isUserProtected(sources, "disposition") || job.getDisposition() != null) {
            return false;
        }
        job.setDisposition(JobDisposition.SKIPPED);
        sources.put("disposition", importProvenance(importItemId, now));
        job.setFieldSources(sources);
        return true;
    }

    static boolean isUserProtected(Map<String, Object> fieldSources, String field) {
        if (fieldSources == null || !fieldSources.containsKey(field)) {
            return false;
        }
        Object marker = fieldSources.get(field);
        if (marker instanceof String text) {
            return "USER".equalsIgnoreCase(text);
        }
        if (marker instanceof Map<?, ?> map) {
            for (String key : List.of("source", "origin", "recordedBy")) {
                Object val = map.get(key);
                if (val instanceof String text && "USER".equalsIgnoreCase(text)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Map<String, Object> copySources(Map<String, Object> existing) {
        return existing == null ? new LinkedHashMap<>() : new LinkedHashMap<>(existing);
    }

    private static Map<String, Object> importProvenance(UUID importItemId, Instant now) {
        Map<String, Object> provenance = new LinkedHashMap<>();
        provenance.put("source", "IMPORT");
        provenance.put("importItemId", importItemId.toString());
        provenance.put("recordedAt", now.toString());
        return provenance;
    }

    private static boolean mergeString(
            Map<String, Object> sources,
            String field,
            String current,
            String incoming,
            java.util.function.Consumer<String> setter,
            Map<String, Object> provenance
    ) {
        if (isUserProtected(sources, field)) {
            return false;
        }
        if (isBlank(current) && !isBlank(incoming)) {
            setter.accept(incoming);
            sources.put(field, provenance);
            return true;
        }
        return false;
    }

    private static boolean mergeList(
            Map<String, Object> sources,
            String field,
            List<String> current,
            List<String> incoming,
            java.util.function.Consumer<List<String>> setter,
            Map<String, Object> provenance
    ) {
        if (isUserProtected(sources, field)) {
            return false;
        }
        if ((current == null || current.isEmpty()) && incoming != null && !incoming.isEmpty()) {
            setter.accept(new ArrayList<>(incoming));
            sources.put(field, provenance);
            return true;
        }
        return false;
    }

    private static WorkModel parseWorkModel(String value) {
        if (isBlank(value)) {
            return WorkModel.UNKNOWN;
        }
        try {
            return WorkModel.valueOf(value);
        } catch (IllegalArgumentException unknown) {
            return WorkModel.UNKNOWN;
        }
    }

    private static Seniority parseSeniority(String value) {
        if (isBlank(value)) {
            return Seniority.UNKNOWN;
        }
        try {
            return Seniority.valueOf(value);
        } catch (IllegalArgumentException unknown) {
            return Seniority.UNKNOWN;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
