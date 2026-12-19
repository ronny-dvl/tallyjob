package com.tallyjob;

import static com.tallyjob.support.ImportFixtures.*;
import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tallyjob.identity.internal.User;
import com.tallyjob.imports.JsonImportReceptionService;
import com.tallyjob.imports.internal.*;
import com.tallyjob.opportunity.internal.Job;
import com.tallyjob.opportunity.internal.JobRepository;
import jakarta.persistence.EntityManager;
import java.io.ByteArrayInputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@Testcontainers
class JsonImportReceptionIT {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");
    @TempDir static Path storage;

    @DynamicPropertySource
    static void configuration(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("tallyjob.imports.storage-directory", () -> storage.toString());
    }

    @Autowired JsonImportReceptionService service;
    @Autowired ImportBatchRepository batches;
    @Autowired ImportItemRepository items;
    @Autowired JobRepository jobs;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate transactions;
    UUID user;

    @BeforeEach
    void owner() { user = createUser(); }

    private UUID createUser() {
        User owner = new User("synthetic-" + UUID.randomUUID(), null);
        transactions.executeWithoutResult(tx -> em.persist(owner));
        return owner.getId();
    }

    @Test
    void receivesChatgptWithExactRawBytesAndNoDomainEffects() throws Exception {
        byte[] bytes = bytes(chatgpt());
        var receipt = receive(user, bytes);
        ImportBatch batch = batches.findByUserIdAndId(user, receipt.batchId()).orElseThrow();
        assertThat(receipt.contractType()).isEqualTo("CHATGPT_INDIVIDUAL");
        assertThat(receipt.status()).isEqualTo("RECEIVED");
        assertThat(batch.getFileSha256()).isEqualTo(ImportJson.hash(bytes));
        assertThat(Files.readAllBytes(storage.resolve(batch.getRawStorageKey()))).isEqualTo(bytes);
        assertThat(item(receipt, 1).getStatus()).isEqualTo(ImportItemStatus.PENDING);
        assertNoDomainEffects();
    }

    @Test
    void preservesArbitraryPrecisionInJsonbAndCanonicalHashAfterReload() throws Exception {
        ObjectNode root = chatgpt();
        BigDecimal exact = new BigDecimal("0.123456789012345678901234567890123456789");
        ((ObjectNode) root.path("job")).put("salary", exact);
        byte[] bytes = bytes(root);
        var receipt = receive(user, bytes);
        ImportItem loaded = item(receipt, 1);
        assertThat(loaded.getPayload().at("/job/salary").decimalValue()).isEqualByComparingTo(exact);
        assertThat(loaded.getEffectKey()).isEqualTo(ImportJson.effectKey(ContractType.CHATGPT_INDIVIDUAL, "1.0", root));
        assertThat(jdbc.queryForObject("SELECT payload #>> '{job,salary}' FROM import_items WHERE id = ?",
                String.class, loaded.getId())).isEqualTo(exact.toPlainString());
    }

    @Test
    void persistsPartiallyValidMuseItemsWithoutBlockingTheValidOnes() throws Exception {
        var root = muse(museItem(), museItem().put("appliedAt", "2026-02-30"));
        var receipt = receive(user, bytes(root));
        assertThat(receipt.status()).isEqualTo("PARTIAL");
        assertThat(item(receipt, 1).getStatus()).isEqualTo(ImportItemStatus.PENDING);
        assertThat(item(receipt, 2).getStatus()).isEqualTo(ImportItemStatus.INVALID);
        assertThat(item(receipt, 2).getPayload().get("appliedAt").asText()).isEqualTo("2026-02-30");
        assertThat(item(receipt, 2).getValidationErrors().toString()).doesNotContain("2026-02-30");
        assertNoDomainEffects();
    }

    @Test
    void invalidEnvelopeBlocksEveryItemAndInvalidSyntaxRetainsSourceBytes() throws Exception {
        var receipt = receive(user, bytes(muse(museItem()).put("exportedAt", "invalid")));
        assertThat(receipt.status()).isEqualTo("INVALID");
        assertThat(receipt.itemCount()).isZero();
        for (String malformed : List.of("{", "{\"x\":1,\"x\":2}", "{} {}")) {
            byte[] source = malformed.getBytes(StandardCharsets.UTF_8);
            var invalid = receive(user, source);
            assertThat(invalid.status()).isEqualTo("INVALID");
            ImportBatch batch = batches.findByUserIdAndId(user, invalid.batchId()).orElseThrow();
            assertThat(Files.readAllBytes(storage.resolve(batch.getRawStorageKey()))).isEqualTo(source);
            assertThat(invalid.itemCount()).isZero();
        }
    }

    @Test
    void unknownVersionAndUnrepresentableJsonbArePreservedForReview() throws Exception {
        var receipt = receive(user, bytes(muse(museItem()).put("schemaVersion", "2.0")));
        assertThat(receipt.contractType()).isEqualTo("UNKNOWN");
        assertThat(receipt.status()).isEqualTo("REVIEW");
        assertThat(receipt.itemCount()).isZero();
        var root = chatgpt();
        ((ObjectNode) root.path("job")).put("salary", new BigDecimal("1e200000"));
        byte[] original = bytes(root);
        var review = receive(user, original);
        ImportBatch batch = batches.findByUserIdAndId(user, review.batchId()).orElseThrow();
        assertThat(review.status()).isEqualTo("REVIEW");
        assertThat(batch.getEnvelope()).isNull();
        assertThat(batch.getValidationErrors().toString()).contains("JSONB_UNREPRESENTABLE");
        assertThat(Files.readAllBytes(storage.resolve(batch.getRawStorageKey()))).isEqualTo(original);
    }

    @Test
    void unrepresentableSchemaVersionsAreArchivedAndPersistedForReviewWithNullProjection() throws Exception {
        for (boolean chat : new boolean[]{true, false}) {
            for (String escaped : List.of("\\u0000", "\\ud800", "\\udc00")) {
                ObjectNode root = chat ? chatgpt() : muse(museItem());
                ObjectNode metadata = chat ? (ObjectNode) root.path("metadata") : root;
                metadata.set("schemaVersion", ImportJson.parse(("\"1.0" + escaped + "\"").getBytes(StandardCharsets.UTF_8)));
                byte[] original = bytes(root);
                var receipt = receive(user, original);
                ImportBatch batch = batches.findByUserIdAndId(user, receipt.batchId()).orElseThrow();
                assertThat(receipt.status()).isEqualTo("REVIEW");
                assertThat(receipt.contractType()).isEqualTo("UNKNOWN");
                assertThat(receipt.itemCount()).isZero();
                assertThat(batch.getSchemaVersion()).isNull();
                assertThat(batch.getEnvelope()).isNull();
                assertThat(batch.getValidationErrors().toString()).contains("JSONB_UNREPRESENTABLE");
                assertThat(batch.getFileSha256()).isEqualTo(ImportJson.hash(original));
                assertThat(Files.readAllBytes(storage.resolve(batch.getRawStorageKey()))).isEqualTo(original);
                var repeated = receive(user, original);
                assertThat(repeated.repeatedFile()).isTrue();
                assertThat(repeated.batchId()).isEqualTo(receipt.batchId());
            }
            ObjectNode root = chat ? chatgpt() : muse(museItem());
            ObjectNode metadata = chat ? (ObjectNode) root.path("metadata") : root;
            metadata.put("schemaVersion", "2.0");
            metadata.put("unrepresentable", "\u0000");
            var receipt = receive(user, bytes(root));
            assertThat(receipt.status()).isEqualTo("REVIEW");
            assertThat(batches.findByUserIdAndId(user, receipt.batchId()).orElseThrow().getSchemaVersion()).isEqualTo("2.0");
        }
        assertNoDomainEffects();
    }

    @Test
    void sameFileIsIdempotentAndIsolatedPerUser() throws Exception {
        byte[] original = bytes(chatgpt());
        var first = receive(user, original);
        var repeated = receive(user, original);
        assertThat(repeated.batchId()).isEqualTo(first.batchId());
        assertThat(repeated.repeatedFile()).isTrue();
        assertThat(items.countByUserIdAndBatchId(user, first.batchId())).isEqualTo(1);
        UUID other = createUser();
        assertThat(receive(other, original).batchId()).isNotEqualTo(first.batchId());
        assertThat(batches.findByUserIdAndId(other, first.batchId())).isEmpty();
    }

    @Test
    void concurrentReceptionsOfSameFileProduceExactlyOneBatchAndItem() throws Exception {
        byte[] original = bytes(chatgpt());
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var futures = List.of(1, 2).stream().map(ignored -> executor.submit(() -> {
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Test start timed out");
                return receive(user, original);
            })).toList();
            start.countDown();
            var first = futures.get(0).get(30, TimeUnit.SECONDS);
            var second = futures.get(1).get(30, TimeUnit.SECONDS);
            assertThat(second.batchId()).isEqualTo(first.batchId());
            assertThat(first.repeatedFile()).isNotEqualTo(second.repeatedFile());
            assertThat(items.countByUserIdAndBatchId(user, first.batchId())).isEqualTo(1);
        }
    }

    @Test
    void conflictingExternalBatchIdsAreSerializedAndRetainedForReview() throws Exception {
        byte[] one = bytes(muse(museItem()));
        byte[] two = bytes(muse(museItem().put("externalId", "synthetic-2")));
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> { start.await(); return receive(user, one); });
            var b = executor.submit(() -> { start.await(); return receive(user, two); });
            start.countDown();
            var first = a.get(30, TimeUnit.SECONDS);
            var second = b.get(30, TimeUnit.SECONDS);
            assertThat(List.of(first.status(), second.status())).containsExactlyInAnyOrder("RECEIVED", "REVIEW");
            var conflict = first.status().equals("REVIEW") ? first : second;
            assertThat(batches.findByUserIdAndId(user, conflict.batchId()).orElseThrow().getValidationErrors().toString())
                    .contains("BATCH_ID_CONFLICT");
            assertThat(item(conflict, 1).getStatus()).isEqualTo(ImportItemStatus.REVIEW);
        }
        assertNoDomainEffects();
    }

    @Test
    void repeatedRecordsWithoutAppliedEffectsAreReviewedNotFalselyMarkedImported() throws Exception {
        var root = chatgpt();
        receive(user, bytes(root));
        var repeat = receive(user, (new String(bytes(root), StandardCharsets.UTF_8) + "\n").getBytes(StandardCharsets.UTF_8));
        assertThat(item(repeat, 1).getStatus()).isEqualTo(ImportItemStatus.REVIEW);
        assertThat(item(repeat, 1).getReviewReasons().toString()).contains("REPEATED_RECORD");
        assertThat(item(repeat, 1).getDuplicateOfItemId()).isNull();
        assertNoDomainEffects();
    }

    @Test
    void previouslyAppliedEffectIsRecordedAsDuplicateWithoutNewDomainEffects() throws Exception {
        byte[] original = bytes(chatgpt());
        var first = receive(user, original);
        ImportItem applied = item(first, 1);
        UUID job = jobs.save(new Job(user)).getId();
        // Synthetic setup representing a future processor's already committed effect, not reception behavior.
        jdbc.update("UPDATE import_items SET status = 'IMPORTED', job_id = ? WHERE id = ?", job, applied.getId());
        var duplicate = receive(user, (new String(original, StandardCharsets.UTF_8) + " ").getBytes(StandardCharsets.UTF_8));
        assertThat(item(duplicate, 1).getStatus()).isEqualTo(ImportItemStatus.DUPLICATE);
        assertThat(item(duplicate, 1).getDuplicateOfItemId()).isEqualTo(applied.getId());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM jobs WHERE user_id = ?", Long.class, user)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM applications WHERE user_id = ?", Long.class, user)).isZero();
    }

    @Test
    void simulationsAndUnconfirmedResultsRemainOutsideDomainTables() throws Exception {
        var root = chatgpt();
        ((ObjectNode) root.path("application")).put("simulated", true);
        assertThat(item(receive(user, bytes(root)), 1).getStatus()).isEqualTo(ImportItemStatus.SIMULATED);
        assertThat(item(receive(user, bytes(muse(museItem().put("confirmedByUser", false)))), 1).getStatus())
                .isEqualTo(ImportItemStatus.REVIEW);
        assertNoDomainEffects();
    }

    @Test
    void exactFileLimitIsAcceptedButOversizeIsNotPartiallyPersisted() throws Exception {
        byte[] source = bytes(chatgpt());
        byte[] exact = new byte[ImportJson.MAX_BYTES];
        Arrays.fill(exact, (byte) ' ');
        System.arraycopy(source, 0, exact, 0, source.length);
        assertThat(receive(user, exact).itemCount()).isEqualTo(1);
        assertThatThrownBy(() -> receive(user, new byte[ImportJson.MAX_BYTES + 1])).isInstanceOf(IllegalArgumentException.class);
        assertThat(batches.findAllByUserId(user, PageRequest.of(0, 10))).hasSize(1);
    }

    @Test
    void overlimitBatchIdAndRecordCountArePreservedWithoutTruncatingItems() throws Exception {
        String external = "a".repeat(256);
        var receipt = receive(user, bytes(muse(museItem()).put("batchId", external)));
        ImportBatch batch = batches.findByUserIdAndId(user, receipt.batchId()).orElseThrow();
        assertThat(batch.getExternalBatchId()).isNull();
        assertThat(batch.getEnvelope().path("batchId").textValue()).isEqualTo(external);
        assertThat(batch.getValidationErrors().toString()).contains("BATCH_ID_LIMIT");
        var root = muse();
        for (int i = 0; i < 501; i++) root.withArray("applications").add(museItem());
        byte[] original = bytes(root);
        var oversized = receive(user, original);
        assertThat(oversized.itemCount()).isZero();
        batch = batches.findByUserIdAndId(user, oversized.batchId()).orElseThrow();
        assertThat(Files.readAllBytes(storage.resolve(batch.getRawStorageKey()))).isEqualTo(original);
    }

    @Test
    void nonexistentUserAndStorageFailureDoNotCreatePartialDatabaseReceipts() throws Exception {
        byte[] source = bytes(chatgpt());
        UUID missing = UUID.randomUUID();
        assertThatThrownBy(() -> receive(missing, source)).isInstanceOf(IllegalArgumentException.class);
        assertThat(Files.exists(storage.resolve(missing.toString()))).isFalse();
        Files.writeString(storage.resolve(user.toString()), "synthetic-file-blocking-directory");
        assertThatThrownBy(() -> receive(user, source)).isInstanceOf(UncheckedIOException.class);
        assertThat(batches.findAllByUserId(user, PageRequest.of(0, 10))).isEmpty();
    }

    private JsonImportReceptionService.Receipt receive(UUID user, byte[] bytes) throws Exception {
        return service.receive(user, "synthetic.json", new ByteArrayInputStream(bytes));
    }

    private ImportItem item(JsonImportReceptionService.Receipt receipt, int number) {
        return items.findByUserIdAndBatchIdAndItemNumber(user, receipt.batchId(), number).orElseThrow();
    }

    private void assertNoDomainEffects() {
        for (String table : List.of("jobs", "applications", "job_analyses", "application_history")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id = ?", Long.class, user)).isZero();
        }
    }
}
