package com.tallyjob.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tallyjob.imports.internal.ImportJson;
import java.io.IOException;
import org.springframework.core.io.ClassPathResource;

/** Only synthetic test data. Schemas/template remain sourced from contracts/. */
public final class ImportFixtures {
    private ImportFixtures() {}

    public static ObjectNode chatgpt() {
        try (var stream = new ClassPathResource("contracts/tallyjob-template-v1.json").getInputStream()) {
            ObjectNode record = (ObjectNode) ImportJson.parse(stream.readAllBytes());
            ((ObjectNode) record.path("job")).put("company", "Synthetic company");
            return record;
        } catch (IOException failure) { throw new AssertionError(failure); }
    }

    public static ObjectNode museItem() {
        try { return (ObjectNode) ImportJson.parse("""
                {"company":"Synthetic company","title":"Synthetic job","source":"INDEED",
                 "applicationPlatform":"INDEED","externalId":"synthetic-1","jobUrl":"https://example.invalid/job/1",
                 "location":null,"workModel":"UNKNOWN","seniority":"UNKNOWN","employmentType":null,
                 "aiProvider":"MUSE","applicationActor":"USER","usedResumeId":"01",
                 "salaryExpectation":null,"currency":"BRL","status":"APPLIED","appliedAt":null,
                 "confirmationEvidence":"Synthetic confirmation","confirmedByUser":true,"simulated":false}
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
        catch (IOException failure) { throw new AssertionError(failure); }
    }

    public static ObjectNode muse(JsonNode... items) {
        ObjectNode root = ImportJson.mapper().createObjectNode();
        root.put("schemaVersion", "1.0").put("recordType", "OPERATIONAL")
                .put("batchId", "synthetic-batch").put("exportedAt", "2026-01-02T12:00:00Z");
        var array = root.putArray("applications");
        for (JsonNode item : items) array.add(item);
        return root;
    }

    public static byte[] bytes(JsonNode node) {
        try { return ImportJson.mapper().writeValueAsBytes(node); }
        catch (IOException failure) { throw new AssertionError(failure); }
    }
}
