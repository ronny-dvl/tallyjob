package com.tallyjob;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tallyjob.analysis.internal.*;
import com.tallyjob.application.internal.*;
import com.tallyjob.curriculum.internal.*;
import com.tallyjob.identity.internal.User;
import com.tallyjob.imports.internal.*;
import com.tallyjob.opportunity.internal.*;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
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
class ImportAnalysisPersistenceIT {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired ImportBatchRepository batches;
    @Autowired ImportItemRepository items;
    @Autowired JobAnalysisRepository analyses;
    @Autowired ApplicationHistoryRepository history;
    @Autowired JobRepository jobs;
    @Autowired ApplicationRepository applications;
    @Autowired ResumeRepository resumes;
    @Autowired ResumeVersionRepository versions;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate transactions;
    @Autowired ObjectMapper json;
    UUID owner;
    UUID other;

    @BeforeEach
    void owners() {
        owner = user();
        other = user();
    }

    private UUID user() {
        User user = new User("synthetic-" + UUID.randomUUID(), null);
        transactions.executeWithoutResult(tx -> em.persist(user));
        return user.getId();
    }

    @Test
    void roundTripsJsonbAndPreservesUnknownFactsWithoutCreatingDefaults() throws Exception {
        ImportBatch batch = batch(owner);
        ObjectNode raw = json.createObjectNode().put("synthetic", true).putNull("score");
        ImportItem item = items.save(new ImportItem(owner, batch.getId(), 1, raw, hash("record"), false, "ANALYZED"));
        raw.put("mutated", true);
        Job job = jobs.save(new Job(owner));
        item.setJobId(job.getId());
        item.setNormalizedPayload(json.readTree("{\"normalized\":true}"));
        items.save(item);
        JobAnalysis analysis = analyses.save(analysis(owner, job.getId(), item.getId(), null, null, null));
        Application app = applications.save(new Application(owner, job.getId(), true, false));
        ApplicationHistory event = history.save(event(owner, app.getId(), null, null));

        ImportItem loaded = items.findByUserIdAndId(owner, item.getId()).orElseThrow();
        assertThat(loaded.getPayload().has("mutated")).isFalse();
        assertThat(loaded.getPayload().get("score").isNull()).isTrue();
        assertThat(loaded.getNormalizedPayload().get("normalized").asBoolean()).isTrue();
        assertThat(loaded.getProcessedAt()).isNull();
        assertThat(loaded.getStatus()).isEqualTo(ImportItemStatus.PENDING);
        JobAnalysis snapshot = analyses.findByUserIdAndId(owner, analysis.getId()).orElseThrow();
        assertThat(snapshot.getRecommendedScore()).isNull();
        assertThat(snapshot.getAnalyzedAt()).isNull();
        assertThat(snapshot.getAnalyzedAtRaw()).isNull();
        assertThat(snapshot.getRecommendedResumeVersionId()).isNull();
        assertThat(snapshot.getRecommendApplication()).isNull();
        assertThat(snapshot.getApplicationPriority()).isNull();
        assertThat(snapshot.getDetails().get("synthetic").asBoolean()).isTrue();
        ((ObjectNode) snapshot.getDetails()).put("changed", true);
        assertThat(snapshot.getDetails().has("changed")).isFalse();
        assertThat(history.findByUserIdAndId(owner, event.getId()).orElseThrow().getEffectiveOn()).isNull();
        assertThat(jdbc.queryForObject("SELECT pg_typeof(payload)::text FROM import_items WHERE id = ?",
                String.class, item.getId())).isEqualTo("jsonb");
        assertThat(jdbc.queryForObject("SELECT details @> '{\"synthetic\":true}' FROM job_analyses WHERE id = ?",
                Boolean.class, analysis.getId())).isTrue();
        assertThat(batches.findByUserIdAndId(owner, batch.getId()).orElseThrow().getExportedAt()).isNull();
    }

    @Test
    void fileHashIsUniquePerOwnerButExternalBatchIdIsNotAKey() {
        String digest = hash("same-file");
        ImportBatch first = batches.save(newBatch(owner, digest));
        expectState("23505", () -> batches.save(newBatch(owner, digest)));
        batches.save(newBatch(other, digest));
        batches.save(newBatch(owner, hash("corrected-file")));
        assertThat(batches.findByUserIdAndFileSha256(owner, digest)).get().extracting(ImportBatch::getId).isEqualTo(first.getId());
        assertThat(batches.findByUserIdAndFileSha256(UUID.randomUUID(), digest)).isEmpty();
    }

    @Test
    void hashesMustBeCanonicalLowercaseSha256AndCannotBeChanged() {
        for (String invalid : List.of("short", "g".repeat(64), "A".repeat(64))) {
            expectState("23514", () -> batches.save(newBatch(owner, invalid)));
        }
        ImportBatch batch = batch(owner);
        expectState("23514", () -> jdbc.update("UPDATE import_batches SET file_sha256 = ? WHERE id = ?", hash("changed"), batch.getId()));
        expectState("23514", () -> items.save(new ImportItem(owner, batch.getId(), 1, json.createObjectNode(), "invalid", false, null)));
        ImportItem item = item(owner, batch, 1, hash("raw"));
        expectState("23514", () -> jdbc.update("UPDATE import_items SET effect_key = ? WHERE id = ?", hash("changed"), item.getId()));
    }

    @Test
    void originalPayloadAndEnvelopeAreImmutableButReviewDataCanChange() {
        ImportBatch batch = batch(owner);
        ImportItem item = item(owner, batch, 1, hash("review"));
        expectState("23514", () -> jdbc.update("UPDATE import_items SET payload = '{\"altered\":true}' WHERE id = ?", item.getId()));
        expectState("23514", () -> jdbc.update("UPDATE import_items SET simulated = true WHERE id = ?", item.getId()));
        expectState("23514", () -> jdbc.update("UPDATE import_batches SET envelope = '{}' WHERE id = ?", batch.getId()));
        item.setStatus(ImportItemStatus.REVIEW);
        item.setReviewReasons(json.createArrayNode().add("synthetic-conflict"));
        item.setResolution(json.createObjectNode().put("decision", "synthetic-review"));
        ImportItem reviewed = items.save(item);
        assertThat(reviewed.getLockVersion()).isEqualTo(1);
        assertThat(items.findByUserIdAndId(owner, item.getId()).orElseThrow().getReviewReasons().get(0).asText())
                .isEqualTo("synthetic-conflict");
    }

    @Test
    void unknownOrInvalidEnvelopesCannotProduceImportedItems() {
        ImportBatch unknown = new ImportBatch(owner, ContractType.UNKNOWN, null, null, hash("unknown"),
                null, null, null, null);
        unknown = batches.save(unknown);
        UUID unknownId = unknown.getId();
        expectState("23514", () -> jdbc.update("UPDATE import_batches SET status = 'PROCESSING', envelope_valid = true WHERE id = ?", unknownId));
        ImportItem unknownItem = item(owner, unknown, 1, hash("unknown-item"));
        UUID job = jobs.save(new Job(owner)).getId();
        expectState("23514", () -> markImported(unknownItem.getId(), job));
        ImportBatch invalid = batch(owner);
        invalid.setEnvelopeValid(false);
        batches.save(invalid);
        ImportItem invalidItem = item(owner, invalid, 1, hash("invalid-envelope-item"));
        expectState("23514", () -> markImported(invalidItem.getId(), job));
    }

    @Test
    void itemStatesAreSeparateAndOneInvalidItemDoesNotPreventAnotherBeingImported() {
        ImportBatch batch = batch(owner);
        ImportItem invalid = item(owner, batch, 1, hash("invalid"));
        invalid.setStatus(ImportItemStatus.INVALID);
        invalid.setValidationErrors(json.createArrayNode().add("synthetic-required-field"));
        items.save(invalid);
        ImportItem valid = item(owner, batch, 2, hash("valid"));
        markImported(valid.getId(), jobs.save(new Job(owner)).getId());
        assertThat(items.findByUserIdAndBatchIdAndItemNumber(owner, batch.getId(), 1).orElseThrow().getStatus()).isEqualTo(ImportItemStatus.INVALID);
        assertThat(items.findByUserIdAndBatchIdAndItemNumber(owner, batch.getId(), 2).orElseThrow().getStatus()).isEqualTo(ImportItemStatus.IMPORTED);
        expectState("23505", () -> item(owner, batch, 2, hash("another-position")));
        expectState("23514", () -> item(owner, batch, 0, hash("zero-position")));
        expectState("23514", () -> jdbc.update("UPDATE import_items SET status = 'OTHER' WHERE id = ?", invalid.getId()));
    }

    @Test
    void effectUniquenessIsPartialAndDuplicatesMustReferenceSameOwnerAndHash() {
        String effect = hash("effect");
        ImportBatch batch = batch(owner);
        ImportItem first = item(owner, batch, 1, effect);
        ImportItem repeated = item(owner, batch(owner), 1, effect);
        UUID job = jobs.save(new Job(owner)).getId();
        markImported(first.getId(), job);
        expectState("23505", () -> markImported(repeated.getId(), job));
        jdbc.update("UPDATE import_items SET status = 'DUPLICATE', duplicate_of_item_id = ? WHERE id = ?", first.getId(), repeated.getId());
        assertThat(items.findAllByUserIdAndEffectKey(owner, effect)).hasSize(2);
        ImportItem wrongHash = item(owner, batch, 2, hash("different"));
        expectState("23503", () -> jdbc.update("UPDATE import_items SET status = 'DUPLICATE', duplicate_of_item_id = ? WHERE id = ?", first.getId(), wrongHash.getId()));
        ImportItem foreign = item(other, batch(other), 1, effect);
        expectState("23514", () -> jdbc.update("UPDATE import_items SET status = 'DUPLICATE', duplicate_of_item_id = ? WHERE id = ?", first.getId(), foreign.getId()));
        markImported(foreign.getId(), jobs.save(new Job(other)).getId());
    }

    @Test
    void concurrentEffectClaimsHaveExactlyOneWinner() throws Exception {
        String effect = hash("concurrent");
        ImportBatch batch = batch(owner);
        ImportItem one = item(owner, batch, 1, effect);
        ImportItem two = item(owner, batch, 2, effect);
        UUID job = jobs.save(new Job(owner)).getId();
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var futures = List.of(one, two).stream().map(item -> executor.submit(() -> {
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting for test start");
                try { markImported(item.getId(), job); return 1; }
                catch (DataIntegrityViolationException collision) {
                    assertThat(((SQLException) collision.getMostSpecificCause()).getSQLState()).isEqualTo("23505");
                    return 0;
                }
            })).toList();
            start.countDown();
            assertThat(futures.get(0).get(20, TimeUnit.SECONDS) + futures.get(1).get(20, TimeUnit.SECONDS)).isEqualTo(1);
        }
    }

    @Test
    void importedIsTerminalAndCannotReleaseItsHashByUpdateOrDelete() {
        ImportItem item = item(owner, batch(owner), 1, hash("terminal"));
        markImported(item.getId(), jobs.save(new Job(owner)).getId());
        expectState("23514", () -> jdbc.update("UPDATE import_items SET status = 'FAILED' WHERE id = ?", item.getId()));
        expectState("23514", () -> jdbc.update("UPDATE import_items SET resolution = '{}' WHERE id = ?", item.getId()));
        expectState("23514", () -> jdbc.update("DELETE FROM import_items WHERE id = ?", item.getId()));
    }

    @Test
    void simulationsAndUnknownSimulationFlagsCannotBeImported() {
        ImportBatch batch = batch(owner);
        ImportItem simulated = items.save(new ImportItem(owner, batch.getId(), 1, json.createObjectNode(), hash("simulated"), true, "APPLIED"));
        simulated.setStatus(ImportItemStatus.SIMULATED);
        items.save(simulated);
        UUID job = jobs.save(new Job(owner)).getId();
        expectState("23514", () -> markImported(simulated.getId(), job));
        expectState("23514", () -> jdbc.update("UPDATE import_items SET job_id = ? WHERE id = ?", job, simulated.getId()));
        ImportItem unknown = items.save(new ImportItem(owner, batch.getId(), 2, json.createObjectNode(), hash("unknown-simulation"), null, null));
        expectState("23514", () -> markImported(unknown.getId(), job));
        assertThat(items.findByUserIdAndId(owner, unknown.getId()).orElseThrow().getSimulated()).isNull();
    }

    @Test
    void foreignKeysEnforceOwnerAndJobApplicationConsistency() {
        ImportBatch batch = batch(owner);
        expectState("23503", () -> item(other, batch, 1, hash("foreign-batch")));
        ImportItem item = item(owner, batch, 1, hash("links"));
        UUID foreignJob = jobs.save(new Job(other)).getId();
        expectState("23503", () -> jdbc.update("UPDATE import_items SET job_id = ? WHERE id = ?", foreignJob, item.getId()));
        UUID job = jobs.save(new Job(owner)).getId();
        UUID anotherJob = jobs.save(new Job(owner)).getId();
        Application app = applications.save(new Application(owner, anotherJob, true, false));
        expectState("23514", () -> jdbc.update("UPDATE import_items SET application_id = ? WHERE id = ?", app.getId(), item.getId()));
        expectState("23503", () -> jdbc.update("UPDATE import_items SET application_id = ?, job_id = ? WHERE id = ?", app.getId(), job, item.getId()));
        jdbc.update("UPDATE import_items SET job_id = ? WHERE id = ?", job, item.getId());
        expectState("23503", () -> analyses.save(analysis(owner, anotherJob, item.getId(), null, null, null)));
        expectState("23503", () -> analyses.save(analysis(other, foreignJob, item.getId(), null, null, null)));
    }

    @Test
    void analysisScoreBoundsResumeVersionAndItemUniquenessAreEnforced() {
        ImportBatch batch = batch(owner);
        UUID job = jobs.save(new Job(owner)).getId();
        ImportItem item = linkedItem(owner, batch, 1, job, null);
        Resume resume = resumes.save(new Resume(owner, "Synthetic", "01"));
        Resume another = resumes.save(new Resume(owner, "Synthetic other", "02"));
        Resume foreign = resumes.save(new Resume(other, "Synthetic foreign", "01"));
        ResumeVersion version = versions.save(new ResumeVersion(owner, resume.getId(), 1, null, null, null));
        expectState("23514", () -> analyses.save(analysis(owner, job, item.getId(), (short) 101, null, null)));
        expectState("23514", () -> analyses.save(analysis(owner, job, item.getId(), (short) -1, null, null)));
        expectState("23514", () -> analyses.save(analysis(owner, job, item.getId(), null, null, version.getId())));
        expectState("23503", () -> analyses.save(analysis(owner, job, item.getId(), null, another.getId(), version.getId())));
        expectState("23503", () -> analyses.save(analysis(owner, job, item.getId(), null, foreign.getId(), null)));
        analyses.save(analysis(owner, job, item.getId(), (short) 0, resume.getId(), version.getId()));
        expectState("23505", () -> analyses.save(analysis(owner, job, item.getId(), null, null, null)));
        ImportItem second = linkedItem(owner, batch, 2, job, null);
        analyses.save(analysis(owner, job, second.getId(), (short) 100, null, null));
    }

    @Test
    void snapshotsAndHistoryRejectUpdatesAndDeletesEvenThroughSql() {
        UUID job = jobs.save(new Job(owner)).getId();
        ImportItem item = linkedItem(owner, batch(owner), 1, job, null);
        JobAnalysis snapshot = analyses.save(analysis(owner, job, item.getId(), null, null, null));
        Application app = applications.save(new Application(owner, job, true, false));
        ApplicationHistory entry = history.save(event(owner, app.getId(), null, null));
        expectState("23514", () -> jdbc.update("UPDATE job_analyses SET recommended_score = 1 WHERE id = ?", snapshot.getId()));
        expectState("23514", () -> jdbc.update("DELETE FROM job_analyses WHERE id = ?", snapshot.getId()));
        expectState("23514", () -> jdbc.update("UPDATE application_history SET changes = '{}' WHERE id = ?", entry.getId()));
        expectState("23514", () -> jdbc.update("DELETE FROM application_history WHERE id = ?", entry.getId()));
        expectState("23503", () -> jdbc.update("DELETE FROM import_items WHERE id = ?", item.getId()));
    }

    @Test
    void historyRequiresCorrectStatusAndSourceAndDeduplicatesAnItemEffect() {
        UUID job = jobs.save(new Job(owner)).getId();
        Application app = applications.save(new Application(owner, job, true, false));
        ImportItem item = linkedItem(owner, batch(owner), 1, job, app.getId());
        ApplicationHistory entry = history.save(event(owner, app.getId(), item.getId(), LocalDate.of(2026, 1, 2)));
        assertThat(history.findByUserIdAndId(owner, entry.getId()).orElseThrow().getEffectiveOn()).isEqualTo(LocalDate.of(2026, 1, 2));
        expectState("23505", () -> history.save(event(owner, app.getId(), item.getId(), null)));
        expectState("23514", () -> history.save(new ApplicationHistory(owner, app.getId(), HistoryEventType.CREATED,
                ApplicationStatus.APPLIED, ApplicationStatus.APPLIED, null, HistoryRecordedBy.USER, null, json.createObjectNode())));
        expectState("23514", () -> history.save(new ApplicationHistory(owner, app.getId(), HistoryEventType.STATUS_CHANGED,
                null, ApplicationStatus.SCREENING, null, HistoryRecordedBy.USER, null, json.createObjectNode())));
        expectState("23514", () -> history.save(new ApplicationHistory(owner, app.getId(), HistoryEventType.CREATED,
                null, ApplicationStatus.APPLIED, null, HistoryRecordedBy.IMPORT, null, json.createObjectNode())));
        UUID anotherJob = jobs.save(new Job(owner)).getId();
        Application another = applications.save(new Application(owner, anotherJob, true, false));
        expectState("23503", () -> history.save(event(owner, another.getId(), item.getId(), null)));
        expectState("23503", () -> history.save(event(other, app.getId(), null, null)));
    }

    @Test
    void readsAreScopedForAllFourRepositories() {
        ImportBatch batch = batch(owner);
        UUID job = jobs.save(new Job(owner)).getId();
        Application app = applications.save(new Application(owner, job, true, false));
        ImportItem item = linkedItem(owner, batch, 1, job, app.getId());
        JobAnalysis snapshot = analyses.save(analysis(owner, job, item.getId(), null, null, null));
        ApplicationHistory entry = history.save(event(owner, app.getId(), item.getId(), null));
        assertThat(batches.findByUserIdAndId(other, batch.getId())).isEmpty();
        assertThat(items.findByUserIdAndId(other, item.getId())).isEmpty();
        assertThat(analyses.findByUserIdAndId(other, snapshot.getId())).isEmpty();
        assertThat(history.findByUserIdAndId(other, entry.getId())).isEmpty();
        assertThat(items.findByUserIdAndBatchIdAndItemNumber(other, batch.getId(), 1)).isEmpty();
        assertThat(items.findAllByUserIdAndEffectKey(other, item.getEffectKey())).isEmpty();
        assertThat(analyses.findByUserIdAndImportItemId(other, item.getId())).isEmpty();
        assertThat(history.findByUserIdAndApplicationIdAndImportItemId(other, app.getId(), item.getId())).isEmpty();
        var page = PageRequest.of(0, 10);
        assertThat(batches.findAllByUserId(other, page)).isEmpty();
        assertThat(items.findAllByUserIdAndBatchId(other, batch.getId(), page)).isEmpty();
        assertThat(analyses.findAllByUserIdAndJobId(other, job, page)).isEmpty();
        assertThat(history.findAllByUserIdAndApplicationId(other, app.getId(), page)).isEmpty();
        assertThat(analyses.findAllByUserIdAndJobId(owner, job, page)).hasSize(1);
        assertThat(history.findAllByUserIdAndApplicationId(owner, app.getId(), page)).hasSize(1);
    }

    @Test
    void batchesAndPendingItemsRejectStaleJpaUpdates() {
        ImportBatch batch = batch(owner);
        ImportBatch first = batches.findByUserIdAndId(owner, batch.getId()).orElseThrow();
        ImportBatch stale = batches.findByUserIdAndId(owner, batch.getId()).orElseThrow();
        first.setStatus(ImportBatchStatus.PROCESSING);
        batches.save(first);
        stale.setStatus(ImportBatchStatus.REVIEW);
        assertThatThrownBy(() -> batches.save(stale)).isInstanceOf(OptimisticLockingFailureException.class);
        ImportItem item = item(owner, batch, 1, hash("optimistic"));
        ImportItem firstItem = items.findByUserIdAndId(owner, item.getId()).orElseThrow();
        ImportItem staleItem = items.findByUserIdAndId(owner, item.getId()).orElseThrow();
        firstItem.setStatus(ImportItemStatus.REVIEW);
        items.save(firstItem);
        staleItem.setStatus(ImportItemStatus.FAILED);
        assertThatThrownBy(() -> items.save(staleItem)).isInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    void databaseRejectsInvalidJsonbShapesAndRequiredFields() {
        ImportBatch batch = batch(owner);
        expectState("23514", () -> jdbc.update("UPDATE import_batches SET validation_errors = '{}' WHERE id = ?", batch.getId()));
        ImportItem item = item(owner, batch, 1, hash("shapes"));
        expectState("23514", () -> jdbc.update("UPDATE import_items SET review_reasons = '{}' WHERE id = ?", item.getId()));
        UUID job = jobs.save(new Job(owner)).getId();
        jdbc.update("UPDATE import_items SET job_id = ? WHERE id = ?", job, item.getId());
        expectState("23514", () -> analyses.save(new JobAnalysis(owner, job, item.getId(), AnalysisProvider.UNKNOWN,
                null, null, null, null, null, null, null, null, null, json.createArrayNode())));
        Application app = applications.save(new Application(owner, job, true, false));
        expectState("23514", () -> history.save(new ApplicationHistory(owner, app.getId(), HistoryEventType.CREATED,
                null, ApplicationStatus.APPLIED, null, HistoryRecordedBy.USER, null, json.createArrayNode())));
    }

    @Test
    void upgradeFromV5AndAllDocumentedIndexesAreAvailable() {
        Flyway previous = Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("synthetic_upgrade").defaultSchema("synthetic_upgrade").target("5").load();
        assertThat(previous.migrate().migrationsExecuted).isEqualTo(5);
        Flyway current = Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("synthetic_upgrade").defaultSchema("synthetic_upgrade").load();
        assertThat(current.migrate().migrationsExecuted).isEqualTo(4);
        current.validate();
        List<String> indexes = jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'", String.class);
        assertThat(indexes).contains("uk_import_batches_file", "ix_import_batches_external", "ix_import_batches_status",
                "uk_import_items_number", "uk_import_items_applied_effect", "ix_import_items_batch_status",
                "ix_import_items_effect", "ix_import_items_job", "ix_import_items_application", "ix_import_items_duplicate",
                "uk_job_analyses_item", "ix_job_analyses_job", "ix_job_analyses_priority", "ix_job_analyses_resume",
                "ix_job_analyses_version", "ix_job_analyses_details", "ix_application_history_timeline",
                "ix_application_history_item", "uk_application_history_effect");
    }

    private ImportBatch newBatch(UUID user, String hash) {
        return new ImportBatch(user, ContractType.CHATGPT_INDIVIDUAL, "1.0", "synthetic-batch", hash,
                "synthetic.json", null, json.createObjectNode().put("synthetic", true), null);
    }

    private ImportBatch batch(UUID user) {
        ImportBatch batch = newBatch(user, hash(UUID.randomUUID().toString()));
        batch.setEnvelopeValid(true);
        return batches.save(batch);
    }

    private ImportItem item(UUID user, ImportBatch batch, int number, String key) {
        return items.save(new ImportItem(user, batch.getId(), number, json.createObjectNode().put("synthetic", true), key, false, "ANALYZED"));
    }

    private ImportItem linkedItem(UUID user, ImportBatch batch, int number, UUID job, UUID app) {
        ImportItem item = item(user, batch, number, hash(UUID.randomUUID().toString()));
        item.setJobId(job);
        item.setApplicationId(app);
        return items.save(item);
    }

    private JobAnalysis analysis(UUID user, UUID job, UUID item, Short score, UUID resume, UUID version) {
        return new JobAnalysis(user, job, item, AnalysisProvider.UNKNOWN, null, null, null, null,
                resume, version, score, null, null, json.createObjectNode().put("synthetic", true));
    }

    private ApplicationHistory event(UUID user, UUID app, UUID item, LocalDate date) {
        return new ApplicationHistory(user, app, HistoryEventType.CREATED, null, ApplicationStatus.APPLIED,
                date, item == null ? HistoryRecordedBy.USER : HistoryRecordedBy.IMPORT, item,
                json.createObjectNode().put("synthetic", true));
    }

    private void markImported(UUID item, UUID job) {
        jdbc.update("UPDATE import_items SET status = 'IMPORTED', job_id = ? WHERE id = ?", job, item);
    }

    private void expectState(String state, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(DataIntegrityViolationException.class,
                failure -> assertThat(failure.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class,
                        sql -> assertThat(sql.getSQLState()).isEqualTo(state)));
    }

    private static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
