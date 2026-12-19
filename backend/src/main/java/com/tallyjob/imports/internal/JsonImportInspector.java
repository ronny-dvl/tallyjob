package com.tallyjob.imports.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Pure inspection only: never creates jobs, applications, analyses or history. */
@Component
public class JsonImportInspector {
    public record Item(int number, JsonNode payload, String effectKey, Boolean simulated,
            String declaredStatus, ImportItemStatus status, JsonNode errors, JsonNode reviewReasons) {}
    public record Inspection(ContractType type, String version, String externalId, Instant exportedAt,
            JsonNode envelope, Boolean envelopeValid, ImportBatchStatus status, JsonNode errors, List<Item> items) {}
    private final ImportSchemas schemas;

    public JsonImportInspector(ImportSchemas schemas) { this.schemas = schemas; }

    public Inspection inspect(byte[] bytes) {
        JsonNode root;
        try { root = ImportJson.parse(bytes); }
        catch (IOException invalid) {
            return blocked(ContractType.UNKNOWN, null, null, null, null, false,
                    ImportBatchStatus.INVALID, "INVALID_JSON", "$");
        }
        boolean chat = root.isObject() && root.has("metadata");
        boolean muse = root.isObject() && (root.has("applications") || root.has("recordType"));
        JsonNode versionNode = chat ? root.path("metadata").path("schemaVersion") : root.path("schemaVersion");
        String version = text(versionNode);
        ContractType type = chat != muse && "1.0".equals(version)
                ? chat ? ContractType.CHATGPT_INDIVIDUAL : ContractType.MUSE_OPERATIONAL : ContractType.UNKNOWN;
        if (!ImportJson.fitsJsonb(root)) {
            String storedVersion = ImportJson.fitsJsonb(versionNode) ? version : null;
            return blocked(type, storedVersion, null, null, null, null, ImportBatchStatus.REVIEW, "JSONB_UNREPRESENTABLE", "$");
        }
        if (type == ContractType.UNKNOWN) {
            String reason = chat && muse ? "AMBIGUOUS_FORMAT" : chat || muse ? "UNSUPPORTED_VERSION" : "UNKNOWN_FORMAT";
            return blocked(type, version, null, null, root, null, ImportBatchStatus.REVIEW, reason, "$");
        }
        if (type == ContractType.CHATGPT_INDIVIDUAL) {
            Item item = inspectItem(type, version, root, 1);
            return new Inspection(type, version, null, null, root.path("metadata").deepCopy(), true,
                    state(List.of(item.status())), array(), List.of(item));
        }
        String external = text(root.path("batchId"));
        ObjectNode envelope = ((ObjectNode) root).deepCopy();
        envelope.remove("applications");
        JsonNode envelopeErrors = schemas.validate(type, true, root);
        boolean valid = envelopeErrors.isEmpty();
        if (external != null && external.getBytes(StandardCharsets.UTF_8).length > 255) {
            return blocked(type, version, null, null, envelope, valid, ImportBatchStatus.REVIEW, "BATCH_ID_LIMIT", "$.batchId");
        }
        if (!valid) return new Inspection(type, version, external, null, envelope, false,
                ImportBatchStatus.INVALID, envelopeErrors, List.of());
        if (root.path("applications").size() > ImportJson.MAX_ITEMS) {
            return blocked(type, version, external, null, envelope, true, ImportBatchStatus.INVALID, "ITEM_LIMIT", "$.applications");
        }
        Instant exported;
        try { exported = OffsetDateTime.parse(root.path("exportedAt").textValue()).toInstant(); }
        catch (java.time.DateTimeException unrepresentable) {
            return blocked(type, version, external, null, envelope, true,
                    ImportBatchStatus.REVIEW, "EXPORTED_AT_UNREPRESENTABLE", "$.exportedAt");
        }
        List<Item> items = new ArrayList<>();
        for (JsonNode record : root.path("applications")) items.add(inspectItem(type, version, record, items.size() + 1));
        return new Inspection(type, version, external, exported, envelope, true,
                state(items.stream().map(Item::status).toList()), array(), List.copyOf(items));
    }

    private Item inspectItem(ContractType type, String version, JsonNode record, int number) {
        JsonNode errors = schemas.validate(type, false, record);
        JsonNode application = type == ContractType.CHATGPT_INDIVIDUAL ? record.path("application") : record;
        Boolean simulated = application.path("simulated").isBoolean() ? application.path("simulated").booleanValue() : null;
        ArrayNode reasons = array();
        ImportItemStatus status = ImportItemStatus.PENDING;
        if (!errors.isEmpty()) status = ImportItemStatus.INVALID;
        else if (Boolean.TRUE.equals(simulated)) status = ImportItemStatus.SIMULATED;
        else if (type == ContractType.MUSE_OPERATIONAL && !application.path("confirmedByUser").asBoolean()) {
            status = ImportItemStatus.REVIEW;
            reasons.addObject().put("code", "RESULT_NOT_CONFIRMED").put("path", "$.confirmedByUser");
        }
        return new Item(number, record, ImportJson.effectKey(type, version, record), simulated,
                text(application.path("status")), status, errors, reasons);
    }

    public static ImportBatchStatus state(List<ImportItemStatus> states) {
        if (states.stream().allMatch(s -> s == ImportItemStatus.INVALID)) return ImportBatchStatus.INVALID;
        if (states.stream().distinct().count() > 1) return ImportBatchStatus.PARTIAL;
        if (states.stream().anyMatch(s -> s == ImportItemStatus.REVIEW)) return ImportBatchStatus.REVIEW;
        return ImportBatchStatus.RECEIVED;
    }

    private Inspection blocked(ContractType type, String version, String id, Instant exported,
            JsonNode envelope, Boolean valid, ImportBatchStatus status, String code, String path) {
        ArrayNode errors = array();
        errors.addObject().put("code", code).put("path", path);
        return new Inspection(type, version, id, exported, envelope, valid, status, errors, List.of());
    }

    private static String text(JsonNode node) { return node.isTextual() ? node.textValue() : null; }
    private static ArrayNode array() { return JsonNodeFactory.instance.arrayNode(); }
}
