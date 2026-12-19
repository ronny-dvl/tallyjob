package com.tallyjob.imports.internal;

import static com.tallyjob.support.ImportFixtures.*;
import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class JsonImportValidationTest {
    private final JsonImportInspector inspector = new JsonImportInspector(new ImportSchemas());
    JsonImportValidationTest() throws IOException {}

    @Test
    void acceptsTheOriginalTemplateWithoutInventingScores() {
        var result = inspector.inspect(bytes(chatgpt()));
        assertThat(result.type()).isEqualTo(ContractType.CHATGPT_INDIVIDUAL);
        assertThat(result.items()).hasSize(1);
        assertThat(result.items().getFirst().status()).isEqualTo(ImportItemStatus.PENDING);
        assertThat(result.items().getFirst().payload().at("/analysis/resumeScores/0/score").isNull()).isTrue();
    }

    @Test
    void validatesMuseEnvelopeSeparatelyFromEachRecordIncludingFormats() {
        var invalidUri = museItem().put("jobUrl", "not a URI");
        var result = inspector.inspect(bytes(muse(museItem(), invalidUri)));
        assertThat(result.envelopeValid()).isTrue();
        assertThat(result.status()).isEqualTo(ImportBatchStatus.PARTIAL);
        assertThat(result.items()).extracting(JsonImportInspector.Item::status)
                .containsExactly(ImportItemStatus.PENDING, ImportItemStatus.INVALID);
        assertThat(result.items().get(1).errors().toString()).contains("SCHEMA_format");
        var badEnvelope = muse(museItem()).put("exportedAt", "yesterday");
        result = inspector.inspect(bytes(badEnvelope));
        assertThat(result.envelopeValid()).isFalse();
        assertThat(result.items()).isEmpty();
    }

    @Test
    void rejectsInvalidDateAndChatgptStatusRules() {
        var record = museItem().put("appliedAt", "2026-02-30");
        assertThat(inspector.inspect(bytes(muse(record))).items().getFirst().status()).isEqualTo(ImportItemStatus.INVALID);
        var chat = chatgpt();
        ((ObjectNode) chat.path("application")).put("status", "APPLIED");
        assertThat(inspector.inspect(bytes(chat)).items().getFirst().status()).isEqualTo(ImportItemStatus.INVALID);
        chat = chatgpt();
        ((ObjectNode) chat.at("/analysis/resumeScores/0")).put("score", 101);
        assertThat(inspector.inspect(bytes(chat)).items().getFirst().status()).isEqualTo(ImportItemStatus.INVALID);
    }

    @Test
    void unknownVersionsAndAmbiguousShapesAreNotAutoAccepted() {
        var root = muse(museItem()).put("schemaVersion", "2.0");
        var result = inspector.inspect(bytes(root));
        assertThat(result.type()).isEqualTo(ContractType.UNKNOWN);
        assertThat(result.status()).isEqualTo(ImportBatchStatus.REVIEW);
        assertThat(result.items()).isEmpty();
        assertThat(result.envelope().get("schemaVersion").asText()).isEqualTo("2.0");
        root.put("schemaVersion", "1.0").set("metadata", chatgpt().get("metadata"));
        assertThat(inspector.inspect(bytes(root)).errors().toString()).contains("AMBIGUOUS_FORMAT");
    }

    @Test
    void strictParsingRejectsDuplicateKeysTrailingDocumentsAndExcessiveDepth() {
        for (String invalid : new String[]{"{\"a\":1,\"a\":2}", "{} {}", "", "[".repeat(129) + "0" + "]".repeat(129)}) {
            assertThatThrownBy(() -> ImportJson.parse(invalid.getBytes(StandardCharsets.UTF_8))).isInstanceOf(IOException.class);
            assertThat(inspector.inspect(invalid.getBytes(StandardCharsets.UTF_8)).status()).isEqualTo(ImportBatchStatus.INVALID);
        }
        assertThatCode(() -> ImportJson.parse(("[".repeat(128) + "0" + "]".repeat(128)).getBytes(StandardCharsets.UTF_8)))
                .doesNotThrowAnyException();
    }

    @Test
    void canonicalizationUsesArbitraryPrecisionAndStableSortedObjectKeys() throws Exception {
        var a = ImportJson.parse("{\"z\":1.0,\"a\":9007199254740993,\"d\":0.12345678901234567890123456789}".getBytes(StandardCharsets.UTF_8));
        var b = ImportJson.parse("{\"d\":0.123456789012345678901234567890,\"a\":9007199254740993,\"z\":1}".getBytes(StandardCharsets.UTF_8));
        assertThat(ImportJson.canonical(a)).isEqualTo(ImportJson.canonical(b));
        assertThat(ImportJson.canonical(a)).contains("9007199254740993", "0.12345678901234567890123456789");
        var c = ((ObjectNode) b).deepCopy().put("a", new java.math.BigInteger("9007199254740992"));
        assertThat(ImportJson.effectKey(ContractType.CHATGPT_INDIVIDUAL, "1.0", a))
                .isNotEqualTo(ImportJson.effectKey(ContractType.CHATGPT_INDIVIDUAL, "1.0", c));
    }

    @Test
    void arraysNullMissingBooleansFormatAndVersionAreDistinctInItemKeys() throws Exception {
        var a = ImportJson.parse("[1,2]".getBytes(StandardCharsets.UTF_8));
        var b = ImportJson.parse("[2,1]".getBytes(StandardCharsets.UTF_8));
        assertThat(ImportJson.effectKey(ContractType.CHATGPT_INDIVIDUAL, "1.0", a))
                .isNotEqualTo(ImportJson.effectKey(ContractType.CHATGPT_INDIVIDUAL, "1.0", b))
                .isNotEqualTo(ImportJson.effectKey(ContractType.MUSE_OPERATIONAL, "1.0", a))
                .isNotEqualTo(ImportJson.effectKey(ContractType.CHATGPT_INDIVIDUAL, "2.0", a));
        assertThat(ImportJson.canonical(ImportJson.parse("{}".getBytes())))
                .isNotEqualTo(ImportJson.canonical(ImportJson.parse("{\"x\":null}".getBytes())));
        assertThat(ImportJson.canonical(ImportJson.parse("false".getBytes()))).isNotEqualTo("0");
    }

    @Test
    void hashesOriginalBytesSeparatelyFromCanonicalRecordContent() throws Exception {
        assertThat(ImportJson.hash("abc".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        byte[] a = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        byte[] b = " { \"a\": 1.0 } ".getBytes(StandardCharsets.UTF_8);
        assertThat(ImportJson.hash(a)).isNotEqualTo(ImportJson.hash(b));
        assertThat(ImportJson.effectKey(ContractType.CHATGPT_INDIVIDUAL, "1.0", ImportJson.parse(a)))
                .isEqualTo(ImportJson.effectKey(ContractType.CHATGPT_INDIVIDUAL, "1.0", ImportJson.parse(b)));
    }

    @Test
    void itemLimitDoesNotSilentlyKeepOnlyTheFirstFiveHundred() {
        var root = muse();
        var records = root.withArray("applications");
        for (int i = 0; i < 500; i++) records.add(museItem());
        assertThat(inspector.inspect(bytes(root)).items()).hasSize(500);
        records.add(museItem());
        var blocked = inspector.inspect(bytes(root));
        assertThat(blocked.items()).isEmpty();
        assertThat(blocked.errors().toString()).contains("ITEM_LIMIT");
    }

    @Test
    void batchIdByteLimitPreservesTheOriginalWithoutAnOversizeIndexedProjection() {
        var root = muse(museItem()).put("batchId", "a".repeat(255));
        assertThat(inspector.inspect(bytes(root)).externalId()).hasSize(255);
        root.put("batchId", "a".repeat(256));
        var blocked = inspector.inspect(bytes(root));
        assertThat(blocked.status()).isEqualTo(ImportBatchStatus.REVIEW);
        assertThat(blocked.externalId()).isNull();
        assertThat(blocked.envelope().path("batchId").asText()).hasSize(256);
        root.put("batchId", "\u00e9".repeat(128));
        assertThat(inspector.inspect(bytes(root)).errors().toString()).contains("BATCH_ID_LIMIT");
    }

    @Test
    void simulationsAndUnconfirmedResultsAreNotReadyForRealEffects() {
        var chat = chatgpt();
        ((ObjectNode) chat.path("application")).put("simulated", true);
        assertThat(inspector.inspect(bytes(chat)).items().getFirst().status()).isEqualTo(ImportItemStatus.SIMULATED);
        assertThat(inspector.inspect(bytes(muse(museItem().put("simulated", true)))).items().getFirst().status())
                .isEqualTo(ImportItemStatus.INVALID);
        assertThat(inspector.inspect(bytes(muse(museItem().put("confirmedByUser", false)))).items().getFirst().status())
                .isEqualTo(ImportItemStatus.REVIEW);
    }

    @Test
    void unrepresentableJsonbValuesAreFlaggedForRawFileReviewNotRounded() throws Exception {
        for (String value : new String[]{"1e200000", "\"\\u0000\"", "\"\\ud800\""}) {
            var record = chatgpt();
            ((ObjectNode) record.path("job")).set("salary", ImportJson.parse(value.getBytes(StandardCharsets.UTF_8)));
            var blocked = inspector.inspect(bytes(record));
            assertThat(blocked.status()).isEqualTo(ImportBatchStatus.REVIEW);
            assertThat(blocked.items()).isEmpty();
            assertThat(blocked.errors().toString()).contains("JSONB_UNREPRESENTABLE");
        }
    }

    @Test
    void unrepresentableSchemaVersionsAreNotProjectedIntoPostgresMetadata() throws Exception {
        for (boolean chat : new boolean[]{true, false}) {
            for (String escaped : new String[]{"\\u0000", "\\ud800", "\\udc00"}) {
                var record = chat ? chatgpt() : muse(museItem());
                ObjectNode metadata = chat ? (ObjectNode) record.path("metadata") : record;
                metadata.set("schemaVersion", ImportJson.parse(("\"1.0" + escaped + "\"").getBytes(StandardCharsets.UTF_8)));
                var blocked = inspector.inspect(bytes(record));
                assertThat(blocked.version()).isNull();
                assertThat(blocked.type()).isEqualTo(ContractType.UNKNOWN);
                assertThat(blocked.status()).isEqualTo(ImportBatchStatus.REVIEW);
                assertThat(blocked.envelope()).isNull();
                assertThat(blocked.items()).isEmpty();
                assertThat(blocked.errors().toString()).contains("JSONB_UNREPRESENTABLE");
            }
            var record = chat ? chatgpt() : muse(museItem());
            ObjectNode metadata = chat ? (ObjectNode) record.path("metadata") : record;
            metadata.put("schemaVersion", "2.0");
            metadata.put("unrepresentable", "\u0000");
            assertThat(inspector.inspect(bytes(record)).version()).isEqualTo("2.0");
        }
    }

    @Test
    void classpathContractsAreCopiedByteForByteFromTheirSingleSource() throws Exception {
        for (String name : new String[]{"tallyjob-chatgpt-schema-v1.json", "tallyjob-muse-contract-v1.json"}) {
            try (var stream = new ClassPathResource("contracts/" + name).getInputStream()) {
                assertThat(stream.readAllBytes()).isEqualTo(Files.readAllBytes(Path.of("..", "contracts", name)));
            }
        }
    }
}
