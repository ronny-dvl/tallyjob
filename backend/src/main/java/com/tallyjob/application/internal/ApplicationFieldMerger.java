package com.tallyjob.application.internal;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tallyjob.application.ApplicationCatalog;
import com.tallyjob.shared.domain.Platform;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Pure field merge, non-regression, provenance, and conflict detection rules for {@link Application}. */
public final class ApplicationFieldMerger {
    public record MergeOutcome(boolean conflict, ObjectNode changes) {}

    private ApplicationFieldMerger() {}

    public static MergeOutcome applyToNew(
            Application app,
            ApplicationCatalog.ApplicationImportData data,
            UUID importItemId,
            Instant now
    ) {
        Map<String, Object> sources = copySources(app.getFieldSources());
        Map<String, Object> provenance = importProvenance(importItemId, now);
        ObjectNode fields = JsonNodeFactory.instance.objectNode();

        Platform platform = data.applicationPlatform() == null ? Platform.UNKNOWN : data.applicationPlatform();
        if (platform != Platform.UNKNOWN) {
            app.setApplicationPlatform(platform);
            sources.put("applicationPlatform", provenance);
            recordChange(fields, "applicationPlatform", null, platform.name());
        }
        if (!isBlank(data.externalApplicationId())) {
            app.setExternalApplicationId(data.externalApplicationId());
            sources.put("externalApplicationId", provenance);
            recordChange(fields, "externalApplicationId", null, data.externalApplicationId());
        }
        if (!isBlank(data.applicationUrl())) {
            app.setApplicationUrl(data.applicationUrl());
            sources.put("applicationUrl", provenance);
            recordChange(fields, "applicationUrl", null, data.applicationUrl());
        }
        AiProvider provider = parseAiProvider(data.assistedAiProvider());
        if (provider != AiProvider.UNKNOWN) {
            app.setAssistedAiProvider(provider);
            sources.put("assistedAiProvider", provenance);
            recordChange(fields, "assistedAiProvider", null, provider.name());
        }
        ApplicationActor actor = parseActor(data.applicationActor());
        if (actor != null) {
            app.setApplicationActor(actor);
            sources.put("applicationActor", provenance);
            recordChange(fields, "applicationActor", null, actor.name());
        }
        String resumeRef = normalizeBlank(data.usedResumeExternalRef());
        if (resumeRef != null) {
            app.setUsedResumeExternalRef(resumeRef);
            sources.put("usedResumeExternalRef", provenance);
            recordChange(fields, "usedResumeExternalRef", null, resumeRef);
        }
        if (data.usedResumeId() != null) {
            app.setUsedResumeId(data.usedResumeId());
            sources.put("usedResumeId", provenance);
            recordChange(fields, "usedResumeId", null, data.usedResumeId().toString());
            if (data.usedResumeVersionId() != null) {
                app.setUsedResumeVersionId(data.usedResumeVersionId());
                sources.put("usedResumeVersionId", provenance);
                recordChange(fields, "usedResumeVersionId", null, data.usedResumeVersionId().toString());
            }
        }
        if (data.appliedOn() != null) {
            app.setAppliedOn(data.appliedOn());
            sources.put("appliedOn", provenance);
            recordChange(fields, "appliedOn", null, data.appliedOn().toString());
        }
        if (!isBlank(data.confirmationEvidence())) {
            app.setConfirmationEvidence(data.confirmationEvidence());
            sources.put("confirmationEvidence", provenance);
            recordChange(fields, "confirmationEvidence", null, data.confirmationEvidence());
        }
        if (data.salaryExpectation() != null) {
            app.setSalaryExpectation(data.salaryExpectation());
            sources.put("salaryExpectation", provenance);
            recordChange(fields, "salaryExpectation", null, data.salaryExpectation());
        }
        if (!isBlank(data.currency())) {
            app.setCurrency(data.currency());
            sources.put("currency", provenance);
            recordChange(fields, "currency", null, data.currency());
        }

        app.setFieldSources(sources);
        ObjectNode changes = JsonNodeFactory.instance.objectNode();
        changes.put("source", "IMPORT");
        changes.set("fields", fields);
        return new MergeOutcome(false, changes);
    }

    public static MergeOutcome mergeIntoExisting(
            Application existing,
            ApplicationCatalog.ApplicationImportData data,
            UUID importItemId,
            Instant now
    ) {
        String incomingResumeRef = normalizeBlank(data.usedResumeExternalRef());
        ApplicationActor incomingActor = parseActor(data.applicationActor());
        LocalDate incomingAppliedOn = data.appliedOn();

        // Check core factual conflicts BEFORE mutating any field.
        if (existing.getUsedResumeExternalRef() != null && incomingResumeRef != null
                && !existing.getUsedResumeExternalRef().equals(incomingResumeRef)) {
            return new MergeOutcome(true, null);
        }
        if (existing.getApplicationActor() != null && incomingActor != null
                && existing.getApplicationActor() != incomingActor) {
            return new MergeOutcome(true, null);
        }
        if (existing.getAppliedOn() != null && incomingAppliedOn != null
                && !existing.getAppliedOn().equals(incomingAppliedOn)) {
            return new MergeOutcome(true, null);
        }

        Map<String, Object> sources = copySources(existing.getFieldSources());
        Map<String, Object> provenance = importProvenance(importItemId, now);
        ObjectNode fields = JsonNodeFactory.instance.objectNode();
        boolean changed = false;

        if (!isUserProtected(sources, "applicationPlatform")) {
            Platform incoming = data.applicationPlatform() == null ? Platform.UNKNOWN : data.applicationPlatform();
            if ((existing.getApplicationPlatform() == null || existing.getApplicationPlatform() == Platform.UNKNOWN)
                    && incoming != Platform.UNKNOWN) {
                existing.setApplicationPlatform(incoming);
                sources.put("applicationPlatform", provenance);
                recordChange(fields, "applicationPlatform", null, incoming.name());
                changed = true;
            }
        }

        changed |= mergeString(sources, fields, "externalApplicationId", existing.getExternalApplicationId(),
                data.externalApplicationId(), existing::setExternalApplicationId, provenance);
        changed |= mergeString(sources, fields, "applicationUrl", existing.getApplicationUrl(),
                data.applicationUrl(), existing::setApplicationUrl, provenance);

        if (!isUserProtected(sources, "assistedAiProvider")) {
            AiProvider incoming = parseAiProvider(data.assistedAiProvider());
            if ((existing.getAssistedAiProvider() == null || existing.getAssistedAiProvider() == AiProvider.UNKNOWN)
                    && incoming != AiProvider.UNKNOWN) {
                existing.setAssistedAiProvider(incoming);
                sources.put("assistedAiProvider", provenance);
                recordChange(fields, "assistedAiProvider", null, incoming.name());
                changed = true;
            }
        }

        if (!isUserProtected(sources, "applicationActor") && existing.getApplicationActor() == null && incomingActor != null) {
            existing.setApplicationActor(incomingActor);
            sources.put("applicationActor", provenance);
            recordChange(fields, "applicationActor", null, incomingActor.name());
            changed = true;
        }

        if (!isUserProtected(sources, "usedResumeExternalRef")
                && isBlank(existing.getUsedResumeExternalRef()) && incomingResumeRef != null) {
            existing.setUsedResumeExternalRef(incomingResumeRef);
            sources.put("usedResumeExternalRef", provenance);
            recordChange(fields, "usedResumeExternalRef", null, incomingResumeRef);
            changed = true;
        }

        if (!isUserProtected(sources, "usedResumeId") && existing.getUsedResumeId() == null && data.usedResumeId() != null) {
            existing.setUsedResumeId(data.usedResumeId());
            sources.put("usedResumeId", provenance);
            recordChange(fields, "usedResumeId", null, data.usedResumeId().toString());
            changed = true;
        }

        if (!isUserProtected(sources, "usedResumeVersionId")
                && existing.getUsedResumeVersionId() == null
                && existing.getUsedResumeId() != null
                && data.usedResumeVersionId() != null
                && existing.getUsedResumeId().equals(data.usedResumeId())) {
            existing.setUsedResumeVersionId(data.usedResumeVersionId());
            sources.put("usedResumeVersionId", provenance);
            recordChange(fields, "usedResumeVersionId", null, data.usedResumeVersionId().toString());
            changed = true;
        }

        if (!isUserProtected(sources, "appliedOn") && existing.getAppliedOn() == null && incomingAppliedOn != null) {
            existing.setAppliedOn(incomingAppliedOn);
            sources.put("appliedOn", provenance);
            recordChange(fields, "appliedOn", null, incomingAppliedOn.toString());
            changed = true;
        }

        changed |= mergeString(sources, fields, "confirmationEvidence", existing.getConfirmationEvidence(),
                data.confirmationEvidence(), existing::setConfirmationEvidence, provenance);

        if (!isUserProtected(sources, "salaryExpectation")
                && existing.getSalaryExpectation() == null && data.salaryExpectation() != null) {
            existing.setSalaryExpectation(data.salaryExpectation());
            sources.put("salaryExpectation", provenance);
            recordChange(fields, "salaryExpectation", null, data.salaryExpectation());
            changed = true;
        }

        changed |= mergeString(sources, fields, "currency", existing.getCurrency(),
                data.currency(), existing::setCurrency, provenance);

        if (changed) {
            existing.setFieldSources(sources);
        }
        ObjectNode changes = JsonNodeFactory.instance.objectNode();
        changes.put("source", "IMPORT");
        changes.set("fields", fields);
        return new MergeOutcome(false, changes);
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

    private static boolean mergeString(
            Map<String, Object> sources,
            ObjectNode fields,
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
            recordChange(fields, field, null, incoming);
            return true;
        }
        return false;
    }

    private static void recordChange(ObjectNode fields, String field, Object before, Object after) {
        ObjectNode delta = fields.putObject(field);
        if (before == null) {
            delta.putNull("before");
        } else {
            delta.put("before", before.toString());
        }
        if (after == null) {
            delta.putNull("after");
        } else if (after instanceof Long num) {
            delta.put("after", num);
        } else {
            delta.put("after", after.toString());
        }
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

    private static AiProvider parseAiProvider(String value) {
        if (isBlank(value)) {
            return AiProvider.UNKNOWN;
        }
        try {
            return AiProvider.valueOf(value);
        } catch (IllegalArgumentException unknown) {
            return AiProvider.UNKNOWN;
        }
    }

    private static ApplicationActor parseActor(String value) {
        if (isBlank(value)) {
            return null;
        }
        return ApplicationActor.valueOf(value);
    }

    private static String normalizeBlank(String value) {
        return isBlank(value) ? null : value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
