package com.tallyjob.imports.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.*;
import java.io.IOException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class ImportSchemas {
    private final JsonSchema chatgpt;
    private final JsonSchema museEnvelope;
    private final JsonSchema museItem;

    public ImportSchemas() throws IOException {
        var config = SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).failFast(true).build();
        var factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
        chatgpt = factory.getSchema(load("tallyjob-chatgpt-schema-v1.json"), config);
        ObjectNode muse = (ObjectNode) load("tallyjob-muse-contract-v1.json");
        museItem = factory.getSchema(muse.at("/properties/applications/items"), config);
        ObjectNode envelope = muse.deepCopy();
        ((ObjectNode) envelope.at("/properties/applications")).put("items", true);
        museEnvelope = factory.getSchema(envelope, config);
    }

    private JsonNode load(String name) throws IOException {
        try (var stream = new ClassPathResource("contracts/" + name).getInputStream()) {
            return ImportJson.parse(stream.readAllBytes());
        }
    }

    /** First error only; do not persist validator messages containing personal values. */
    public JsonNode validate(ContractType type, boolean envelope, JsonNode input) {
        JsonSchema schema = type == ContractType.CHATGPT_INDIVIDUAL ? chatgpt : envelope ? museEnvelope : museItem;
        var errors = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
        try {
            for (ValidationMessage error : schema.validate(input)) add(errors, error);
        } catch (JsonSchemaException failure) {
            if (failure.getValidationMessage() == null) throw failure;
            add(errors, failure.getValidationMessage());
        }
        return errors;
    }

    private void add(com.fasterxml.jackson.databind.node.ArrayNode errors, ValidationMessage error) {
        errors.addObject().put("code", "SCHEMA_" + error.getType()).put("path", error.getInstanceLocation().toString());
    }
}
