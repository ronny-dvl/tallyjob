package com.tallyjob;

import static com.tallyjob.support.ImportFixtures.*;
import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tallyjob.analysis.internal.JobAnalysis;
import com.tallyjob.analysis.internal.JobAnalysisRepository;
import com.tallyjob.application.internal.Application;
import com.tallyjob.application.internal.ApplicationActor;
import com.tallyjob.application.internal.ApplicationHistory;
import com.tallyjob.application.internal.ApplicationHistoryRepository;
import com.tallyjob.application.internal.ApplicationRepository;
import com.tallyjob.application.internal.ApplicationStatus;
import com.tallyjob.application.internal.HistoryEventType;
import com.tallyjob.application.internal.HistoryRecordedBy;
import com.tallyjob.curriculum.internal.Resume;
import com.tallyjob.curriculum.internal.ResumeRepository;
import com.tallyjob.curriculum.internal.ResumeVersion;
import com.tallyjob.curriculum.internal.ResumeVersionRepository;
import com.tallyjob.identity.internal.User;
import com.tallyjob.imports.JsonImportProcessingService;
import com.tallyjob.imports.JsonImportReceptionService;
import com.tallyjob.imports.internal.ContractType;
import com.tallyjob.imports.internal.ImportBatch;
import com.tallyjob.imports.internal.ImportBatchRepository;
import com.tallyjob.imports.internal.ImportBatchStatus;
import com.tallyjob.imports.internal.ImportItem;
import com.tallyjob.imports.internal.ImportItemRepository;
import com.tallyjob.imports.internal.ImportItemStatus;
import com.tallyjob.imports.internal.ImportJson;
import com.tallyjob.opportunity.internal.Job;
import com.tallyjob.opportunity.internal.JobDisposition;
import com.tallyjob.opportunity.internal.JobRepository;
import com.tallyjob.shared.domain.Platform;
import jakarta.persistence.EntityManager;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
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
class JsonImportProcessingIT {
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

    @Autowired JsonImportReceptionService reception;
    @Autowired JsonImportProcessingService processor;
    @Autowired ImportBatchRepository batches;
    @Autowired ImportItemRepository items;
    @Autowired JobRepository jobs;
    @Autowired ApplicationRepository applications;
    @Autowired ApplicationHistoryRepository history;
    @Autowired JobAnalysisRepository analyses;
    @Autowired ResumeRepository resumes;
    @Autowired ResumeVersionRepository resumeVersions;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate transactions;
    UUID user;

    @BeforeEach
    void owner() {
        user = createUser();
    }

    private UUID createUser() {
        User owner = new User("synthetic-" + UUID.randomUUID(), null);
        transactions.executeWithoutResult(tx -> em.persist(owner));
        return owner.getId();
    }

    @Test
    void processesChatGptAnalyzedWithoutCreatingApplication() throws Exception {
        ObjectNode root = enrichedChatGpt("ANALYZED", "INDEED", "ext-an-1",
                "https://br.indeed.com/viewjob?jk=ext-an-1&utm_source=test", null, false);
        var receipt = receive(user, root);
        var result = processor.processBatch(user, receipt.batchId());

        assertThat(result.status()).isEqualTo("COMPLETED");
        assertThat(result.importedCount()).isEqualTo(1);
        ImportBatch batch = batches.findByUserIdAndId(user, receipt.batchId()).orElseThrow();
        assertThat(batch.getStatus()).isEqualTo(ImportBatchStatus.COMPLETED);
        assertThat(batch.getProcessedAt()).isNotNull();

        ImportItem item = items.findByUserIdAndBatchIdAndItemNumber(user, receipt.batchId(), 1).orElseThrow();
        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.IMPORTED);
        assertThat(item.getJobId()).isNotNull();
        assertThat(item.getApplicationId()).isNull();

        Job job = jobs.findByUserIdAndId(user, item.getJobId()).orElseThrow();
        assertThat(job.getCanonicalUrl()).isEqualTo("https://br.indeed.com/viewjob?jk=ext-an-1");
        assertThat(job.getDescription()).isEqualTo("Synthetic job description");
        assertThat(job.getResponsibilities()).containsExactly("Build services");

        JobAnalysis analysis = analyses.findByUserIdAndImportItemId(user, item.getId()).orElseThrow();
        assertThat(analysis.getRecommendedResumeExternalRef()).isEqualTo("01");
        assertThat(analysis.getRecommendedScore()).isEqualTo((short) 88);
        assertThat(analysis.getAnalyzedAt()).isEqualTo(Instant.parse("2026-01-10T10:15:30Z"));
        assertThat(applications.findAllByUserId(user, PageRequest.of(0, 10))).isEmpty();
        assertThat(history.findAllByUserId(user, PageRequest.of(0, 10))).isEmpty();
    }

    @Test
    void processesChatGptSkippedAndDoesNotOverrideDispositionWhenApplicationExists() throws Exception {
        ObjectNode skipped = enrichedChatGpt("SKIPPED", "INDEED", "ext-skip-1",
                "https://br.indeed.com/viewjob?jk=ext-skip-1", null, false);
        var skippedReceipt = receive(user, skipped);
        processor.processBatch(user, skippedReceipt.batchId());

        ImportItem skippedItem = items.findByUserIdAndBatchIdAndItemNumber(user, skippedReceipt.batchId(), 1).orElseThrow();
        Job skippedJob = jobs.findByUserIdAndId(user, skippedItem.getJobId()).orElseThrow();
        assertThat(skippedJob.getDisposition()).isEqualTo(JobDisposition.SKIPPED);
        assertThat(applications.findAllByUserId(user, PageRequest.of(0, 10))).isEmpty();

        // Now create an applied job first via Muse, then import ChatGPT SKIPPED for the same job
        ObjectNode museBatch = muse(museItem()
                .put("externalId", "ext-skip-2")
                .put("jobUrl", "https://br.indeed.com/viewjob?jk=ext-skip-2"));
        var museReceipt = receive(user, museBatch);
        processor.processBatch(user, museReceipt.batchId());

        ObjectNode lateSkip = enrichedChatGpt("SKIPPED", "INDEED", "ext-skip-2",
                "https://br.indeed.com/viewjob?jk=ext-skip-2", null, false);
        var lateReceipt = receive(user, lateSkip);
        processor.processBatch(user, lateReceipt.batchId());

        ImportItem museItem = items.findByUserIdAndBatchIdAndItemNumber(user, museReceipt.batchId(), 1).orElseThrow();
        Job appliedJob = jobs.findByUserIdAndId(user, museItem.getJobId()).orElseThrow();
        assertThat(appliedJob.getDisposition()).isNull();
        assertThat(appliedJob.getDescription()).isEqualTo("Synthetic job description");
        assertThat(applications.findByUserIdAndJobId(user, appliedJob.getId())).isPresent();
    }

    @Test
    void processesChatGptAppliedWithNullActorAndHistoryAndAnalysis() throws Exception {
        ObjectNode applied = enrichedChatGpt("APPLIED", "INDEED", "ext-app-1",
                "https://br.indeed.com/viewjob?jk=ext-app-1", "01", true);
        var receipt = receive(user, applied);
        var result = processor.processBatch(user, receipt.batchId());

        assertThat(result.status()).isEqualTo("COMPLETED");
        ImportItem item = items.findByUserIdAndBatchIdAndItemNumber(user, receipt.batchId(), 1).orElseThrow();
        assertThat(item.getStatus()).isEqualTo(ImportItemStatus.IMPORTED);
        assertThat(item.getApplicationId()).isNotNull();

        Application app = applications.findByUserIdAndId(user, item.getApplicationId()).orElseThrow();
        assertThat(app.getAssistedAiProvider().name()).isEqualTo("OPENAI");
        assertThat(app.getApplicationActor()).isNull();
        assertThat(app.isConfirmedByUser()).isTrue();
        assertThat(app.isSimulated()).isFalse();
        assertThat(app.getUsedResumeExternalRef()).isEqualTo("01");

        assertThat(analyses.findByUserIdAndImportItemId(user, item.getId())).isPresent();
        List<ApplicationHistory> events = history
                .findAllByUserIdAndApplicationId(user, app.getId(), PageRequest.of(0, 10)).getContent();
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().getEventType()).isEqualTo(HistoryEventType.CREATED);
        assertThat(events.getFirst().getRecordedBy()).isEqualTo(HistoryRecordedBy.IMPORT);
        assertThat(events.getFirst().getImportItemId()).isEqualTo(item.getId());
    }

    @Test
    void processesPartialMuseBatchAndRoutesPendingUnconfirmedToReview() throws Exception {
        ObjectNode batch = muse(
                museItem().put("externalId", "m-1").put("jobUrl", "https://br.indeed.com/viewjob?jk=m-1")
                        .put("salaryExpectation", 8500).put("applicationActor", "MUSE"),
                museItem().put("externalId", "m-2").put("jobUrl", "https://br.indeed.com/viewjob?jk=m-2")
                        .put("confirmedByUser", false),
                museItem().put("externalId", "m-3").put("jobUrl", "https://br.indeed.com/viewjob?jk=m-3")
                        .put("applicationActor", "USER")
        );
        var receipt = receive(user, batch);
        var result = processor.processBatch(user, receipt.batchId());

        assertThat(result.status()).isEqualTo("PARTIAL");
        assertThat(result.importedCount()).isEqualTo(2);
        assertThat(result.reviewCount()).isEqualTo(1);
        assertThat(items.findByUserIdAndBatchIdAndItemNumber(user, receipt.batchId(), 1).orElseThrow().getStatus())
                .isEqualTo(ImportItemStatus.IMPORTED);
        assertThat(items.findByUserIdAndBatchIdAndItemNumber(user, receipt.batchId(), 2).orElseThrow().getStatus())
                .isEqualTo(ImportItemStatus.REVIEW);
        assertThat(items.findByUserIdAndBatchIdAndItemNumber(user, receipt.batchId(), 3).orElseThrow().getStatus())
                .isEqualTo(ImportItemStatus.IMPORTED);
        assertThat(jobs.findAllByUserId(user, PageRequest.of(0, 10))).hasSize(2);
        assertThat(applications.findAllByUserId(user, PageRequest.of(0, 10))).hasSize(2);
        assertThat(analyses.findAllByUserId(user, PageRequest.of(0, 10))).isEmpty();

        // Also test a PENDING Muse item with confirmedByUser = false
        UUID manualBatchId = insertEligibleBatch(user, ContractType.MUSE_OPERATIONAL);
        ObjectNode unconfirmed = museItem().put("externalId", "m-unconf").put("confirmedByUser", false);
        ImportItem pendingUnconfirmed = items.save(new ImportItem(
                user, manualBatchId, 1, unconfirmed,
                ImportJson.effectKey(ContractType.MUSE_OPERATIONAL, "1.0", unconfirmed), false, "APPLIED"));
        var unconfirmedResult = processor.processBatch(user, manualBatchId);
        assertThat(unconfirmedResult.status()).isEqualTo("REVIEW");
        ImportItem reloaded = items.findByUserIdAndId(user, pendingUnconfirmed.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(ImportItemStatus.REVIEW);
        assertThat(reloaded.getReviewReasons().toString()).contains("UNCONFIRMED_APPLICATION");
    }

    @Test
    void reconcilesCrossSourceInBothDirectionsAndEnrichesWithoutRegression() throws Exception {
        // Direction 1: ChatGPT ANALYZED -> Muse APPLIED
        var chat1 = receive(user, enrichedChatGpt("ANALYZED", "INDEED", "cross-1",
                "https://br.indeed.com/viewjob?jk=cross-1&utm_source=abc", null, false));
        processor.processBatch(user, chat1.batchId());
        var muse1 = receive(user, muse(museItem()
                .put("externalId", "cross-1")
                .put("jobUrl", "https://br.indeed.com/viewjob?jk=cross-1&fbclid=xyz")
                .put("salaryExpectation", 10000)));
        processor.processBatch(user, muse1.batchId());

        UUID job1 = items.findByUserIdAndBatchIdAndItemNumber(user, chat1.batchId(), 1).orElseThrow().getJobId();
        assertThat(items.findByUserIdAndBatchIdAndItemNumber(user, muse1.batchId(), 1).orElseThrow().getJobId())
                .isEqualTo(job1);
        assertThat(analyses.findAllByUserIdAndJobId(user, job1, PageRequest.of(0, 10))).hasSize(1);
        assertThat(applications.findByUserIdAndJobId(user, job1)).isPresent();

        // Direction 2: Muse APPLIED -> ChatGPT ANALYZED
        var muse2 = receive(user, muse(museItem()
                .put("externalId", "cross-2")
                .put("jobUrl", "https://br.indeed.com/viewjob?jk=cross-2")
                .put("applicationActor", "MUSE")).put("batchId", "cross-2-batch"));
        processor.processBatch(user, muse2.batchId());
        var chat2 = receive(user, enrichedChatGpt("ANALYZED", "INDEED", "cross-2",
                "https://br.indeed.com/viewjob?jk=cross-2&gclid=999", null, false));
        processor.processBatch(user, chat2.batchId());

        UUID job2 = items.findByUserIdAndBatchIdAndItemNumber(user, muse2.batchId(), 1).orElseThrow().getJobId();
        assertThat(items.findByUserIdAndBatchIdAndItemNumber(user, chat2.batchId(), 1).orElseThrow().getJobId())
                .isEqualTo(job2);
        Job enriched = jobs.findByUserIdAndId(user, job2).orElseThrow();
        assertThat(enriched.getDescription()).isEqualTo("Synthetic job description");
        assertThat(enriched.getResponsibilities()).containsExactly("Build services");
        assertThat(enriched.getRequiredQualifications()).containsExactly("Java 21");
        assertThat(enriched.getBenefits()).containsExactly("Health");
        assertThat(analyses.findAllByUserIdAndJobId(user, job2, PageRequest.of(0, 10))).hasSize(1);
        assertThat(applications.findByUserIdAndJobId(user, job2)).isPresent();

        // Status non-regression: advance to INTERVIEW, then re-import Muse APPLIED filling missing fields
        Application existingApp = applications.findByUserIdAndJobId(user, job2).orElseThrow();
        transactions.executeWithoutResult(tx -> {
            Application managed = applications.findByUserIdAndId(user, existingApp.getId()).orElseThrow();
            managed.setStatus(ApplicationStatus.INTERVIEW);
            applications.save(managed);
        });
        var museEnrich = receive(user, muse(museItem()
                .put("externalId", "cross-2")
                .put("jobUrl", "https://br.indeed.com/viewjob?jk=cross-2")
                .put("applicationActor", "MUSE")
                .put("appliedAt", "2026-01-12")).put("batchId", "cross-2-enrich"));
        processor.processBatch(user, museEnrich.batchId());

        Application afterEnrich = applications.findByUserIdAndJobId(user, job2).orElseThrow();
        assertThat(afterEnrich.getStatus()).isEqualTo(ApplicationStatus.INTERVIEW);
        assertThat(afterEnrich.getAppliedOn()).isEqualTo(LocalDate.of(2026, 1, 12));
        List<ApplicationHistory> events = history
                .findAllByUserIdAndApplicationId(user, afterEnrich.getId(), PageRequest.of(0, 10)).getContent();
        assertThat(events).extracting(ApplicationHistory::getEventType)
                .containsExactlyInAnyOrder(HistoryEventType.CREATED, HistoryEventType.DATA_UPDATED);
    }

    @Test
    void rollsBackDomainChangesOnApplicationConflictAndAmbiguousJobMatch() throws Exception {
        // Setup existing application with resume 01
        var initial = receive(user, muse(museItem()
                .put("externalId", "conf-1")
                .put("jobUrl", "https://br.indeed.com/viewjob?jk=conf-1")
                .put("usedResumeId", "01")
                .put("applicationActor", "USER")));
        processor.processBatch(user, initial.batchId());

        // Incoming ChatGPT APPLIED with richer job description but conflicting usedResumeId = "02"
        ObjectNode conflictChat = enrichedChatGpt("APPLIED", "INDEED", "conf-1",
                "https://br.indeed.com/viewjob?jk=conf-1", "02", true);
        var conflictReceipt = receive(user, conflictChat);
        var conflictResult = processor.processBatch(user, conflictReceipt.batchId());

        assertThat(conflictResult.status()).isEqualTo("REVIEW");
        ImportItem conflictItem = items.findByUserIdAndBatchIdAndItemNumber(user, conflictReceipt.batchId(), 1).orElseThrow();
        assertThat(conflictItem.getStatus()).isEqualTo(ImportItemStatus.REVIEW);
        assertThat(conflictItem.getReviewReasons().toString()).contains("APPLICATION_CONFLICT");

        // Job description must NOT have been committed (rolled back cleanly)
        Job unchangedJob = jobs.findByUserIdAndSourcePlatformAndExternalId(user, Platform.INDEED, "conf-1").orElseThrow();
        assertThat(unchangedJob.getDescription()).isNull();
        assertThat(analyses.findAllByUserIdAndJobId(user, unchangedJob.getId(), PageRequest.of(0, 10))).isEmpty();

        // AMBIGUOUS_JOB_MATCH: two separate jobs matching externalId vs canonicalUrl
        transactions.executeWithoutResult(tx -> {
            Job a = new Job(user);
            a.setSourcePlatform(Platform.INDEED);
            a.setExternalId("amb-ext");
            jobs.save(a);
            Job b = new Job(user);
            b.setSourcePlatform(Platform.INDEED);
            b.setCanonicalUrl("https://br.indeed.com/viewjob?jk=amb-url");
            jobs.save(b);
        });
        var ambiguousReceipt = receive(user, muse(museItem()
                .put("externalId", "amb-ext")
                .put("jobUrl", "https://br.indeed.com/viewjob?jk=amb-url")).put("batchId", "amb-batch"));
        var ambiguousResult = processor.processBatch(user, ambiguousReceipt.batchId());

        assertThat(ambiguousResult.status()).isEqualTo("REVIEW");
        ImportItem ambItem = items.findByUserIdAndBatchIdAndItemNumber(user, ambiguousReceipt.batchId(), 1).orElseThrow();
        assertThat(ambItem.getStatus()).isEqualTo(ImportItemStatus.REVIEW);
        assertThat(ambItem.getReviewReasons().toString()).contains("AMBIGUOUS_JOB_MATCH");
    }

    @Test
    void handlesSimulatedAndDuplicateEffectKeyWithoutDomainSideEffects() throws Exception {
        ObjectNode sim = enrichedChatGpt("APPLIED", "INDEED", "sim-1",
                "https://br.indeed.com/viewjob?jk=sim-1", "01", true);
        ((ObjectNode) sim.path("application")).put("simulated", true);
        var simReceipt = receive(user, sim);
        var simResult = processor.processBatch(user, simReceipt.batchId());

        assertThat(simResult.status()).isEqualTo("COMPLETED");
        assertThat(simResult.simulatedCount()).isEqualTo(1);
        ImportItem simItem = items.findByUserIdAndBatchIdAndItemNumber(user, simReceipt.batchId(), 1).orElseThrow();
        assertThat(simItem.getJobId()).isNull();
        assertThat(simItem.getApplicationId()).isNull();
        assertThat(jobs.findAllByUserId(user, PageRequest.of(0, 10))).isEmpty();

        // Real import followed by a second PENDING item with the exact same effect_key
        ObjectNode real = enrichedChatGpt("ANALYZED", "INDEED", "dup-1",
                "https://br.indeed.com/viewjob?jk=dup-1", null, false);
        var firstReceipt = receive(user, real);
        processor.processBatch(user, firstReceipt.batchId());
        ImportItem originalItem = items.findByUserIdAndBatchIdAndItemNumber(user, firstReceipt.batchId(), 1).orElseThrow();

        UUID dupBatchId = insertEligibleBatch(user, ContractType.CHATGPT_INDIVIDUAL);
        ImportItem pendingDup = items.save(new ImportItem(
                user, dupBatchId, 1, real, originalItem.getEffectKey(), false, "ANALYZED"));
        var dupResult = processor.processBatch(user, dupBatchId);

        assertThat(dupResult.status()).isEqualTo("COMPLETED");
        assertThat(dupResult.duplicateCount()).isEqualTo(1);
        ImportItem reloadedDup = items.findByUserIdAndId(user, pendingDup.getId()).orElseThrow();
        assertThat(reloadedDup.getStatus()).isEqualTo(ImportItemStatus.DUPLICATE);
        assertThat(reloadedDup.getDuplicateOfItemId()).isEqualTo(originalItem.getId());
        assertThat(jobs.findAllByUserId(user, PageRequest.of(0, 10))).hasSize(1);
        assertThat(analyses.findAllByUserId(user, PageRequest.of(0, 10))).hasSize(1);
    }

    @Test
    void linksResumeAndLatestVersionWhenPresentAndAllowsNullWhenAbsent() throws Exception {
        UUID resumeId = transactions.execute(tx -> {
            Resume r = resumes.save(new Resume(user, "Java Resume", "01"));
            resumeVersions.save(new ResumeVersion(user, r.getId(), 1, null, null, "v1"));
            resumeVersions.save(new ResumeVersion(user, r.getId(), 2, null, null, "v2"));
            return r.getId();
        });
        UUID latestVersionId = resumeVersions.findByUserIdAndResumeIdAndVersionNumber(user, resumeId, 2)
                .orElseThrow().getId();

        var withResume = receive(user, enrichedChatGpt("APPLIED", "INDEED", "res-1",
                "https://br.indeed.com/viewjob?jk=res-1", "01", true));
        processor.processBatch(user, withResume.batchId());
        ImportItem item1 = items.findByUserIdAndBatchIdAndItemNumber(user, withResume.batchId(), 1).orElseThrow();
        Application app1 = applications.findByUserIdAndId(user, item1.getApplicationId()).orElseThrow();
        assertThat(app1.getUsedResumeId()).isEqualTo(resumeId);
        assertThat(app1.getUsedResumeVersionId()).isEqualTo(latestVersionId);
        JobAnalysis analysis1 = analyses.findByUserIdAndImportItemId(user, item1.getId()).orElseThrow();
        assertThat(analysis1.getRecommendedResumeId()).isEqualTo(resumeId);
        assertThat(analysis1.getRecommendedResumeVersionId()).isEqualTo(latestVersionId);

        // Resume "02" is NOT registered -> refs stored, FKs remain null, no resume created
        var missingResume = receive(user, muse(museItem()
                .put("externalId", "res-2")
                .put("jobUrl", "https://br.indeed.com/viewjob?jk=res-2")
                .put("usedResumeId", "02")));
        processor.processBatch(user, missingResume.batchId());
        ImportItem item2 = items.findByUserIdAndBatchIdAndItemNumber(user, missingResume.batchId(), 1).orElseThrow();
        Application app2 = applications.findByUserIdAndId(user, item2.getApplicationId()).orElseThrow();
        assertThat(app2.getUsedResumeExternalRef()).isEqualTo("02");
        assertThat(app2.getUsedResumeId()).isNull();
        assertThat(app2.getUsedResumeVersionId()).isNull();
        assertThat(resumes.findAllByUserId(user, PageRequest.of(0, 10))).hasSize(1);
    }

    @Test
    void enforcesStrictTenantIsolationAndRejectsIneligibleBatches() throws Exception {
        UUID otherUser = createUser();
        ObjectNode batch = muse(museItem()
                .put("externalId", "iso-1")
                .put("jobUrl", "https://br.indeed.com/viewjob?jk=iso-1"));

        var receiptA = receive(user, batch);
        var receiptB = receive(otherUser, batch);

        assertThatThrownBy(() -> processor.processBatch(otherUser, receiptA.batchId()))
                .isInstanceOf(IllegalArgumentException.class);

        processor.processBatch(user, receiptA.batchId());
        processor.processBatch(otherUser, receiptB.batchId());

        UUID jobA = items.findByUserIdAndBatchIdAndItemNumber(user, receiptA.batchId(), 1).orElseThrow().getJobId();
        UUID jobB = items.findByUserIdAndBatchIdAndItemNumber(otherUser, receiptB.batchId(), 1).orElseThrow().getJobId();
        assertThat(jobA).isNotEqualTo(jobB);
        assertThat(jobs.findByUserIdAndId(otherUser, jobA)).isEmpty();

        var invalidReceipt = receive(user, muse(museItem()).put("exportedAt", "bad"));
        assertThatThrownBy(() -> processor.processBatch(user, invalidReceipt.batchId()))
                .isInstanceOf(IllegalStateException.class);
        var unknownReceipt = receive(user, muse(museItem()).put("schemaVersion", "2.0"));
        assertThatThrownBy(() -> processor.processBatch(user, unknownReceipt.batchId()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void repeatedProcessBatchOnCompletedBatchIsNoOp() throws Exception {
        ObjectNode root = enrichedChatGpt("ANALYZED", "INDEED", "noop-1",
                "https://br.indeed.com/viewjob?jk=noop-1", null, false);
        var receipt = receive(user, root);
        var first = processor.processBatch(user, receipt.batchId());
        assertThat(first.status()).isEqualTo("COMPLETED");
        assertThat(first.processedCount()).isEqualTo(1);

        ImportBatch afterFirst = batches.findByUserIdAndId(user, receipt.batchId()).orElseThrow();
        Instant processedAt = afterFirst.getProcessedAt();
        long lockVersion = afterFirst.getLockVersion();

        var second = processor.processBatch(user, receipt.batchId());
        assertThat(second.batchId()).isEqualTo(receipt.batchId());
        assertThat(second.status()).isEqualTo("COMPLETED");
        assertThat(second.processedCount()).isZero();
        assertThat(second.importedCount()).isEqualTo(1);

        ImportBatch afterSecond = batches.findByUserIdAndId(user, receipt.batchId()).orElseThrow();
        assertThat(afterSecond.getStatus()).isEqualTo(ImportBatchStatus.COMPLETED);
        assertThat(afterSecond.getProcessedAt()).isEqualTo(processedAt);
        assertThat(afterSecond.getLockVersion()).isEqualTo(lockVersion);
    }

    private UUID insertEligibleBatch(UUID owner, ContractType type) {
        ImportBatch batch = new ImportBatch(
                owner, type, "1.0", null,
                ImportJson.hash((UUID.randomUUID().toString()).getBytes()),
                "synthetic.json", null, null, null);
        batch.setEnvelopeValid(true);
        batch.setStatus(ImportBatchStatus.RECEIVED);
        return batches.save(batch).getId();
    }

    private JsonImportReceptionService.Receipt receive(UUID owner, ObjectNode root) throws Exception {
        return reception.receive(owner, "synthetic.json", new ByteArrayInputStream(bytes(root)));
    }

    private static ObjectNode enrichedChatGpt(
            String status, String source, String externalId, String jobUrl,
            String usedResumeId, boolean confirmed
    ) {
        ObjectNode root = chatgpt();
        ObjectNode metadata = (ObjectNode) root.path("metadata");
        metadata.put("aiProvider", "OPENAI").put("aiModel", "synthetic-model")
                .put("analyzedAt", "2026-01-10T10:15:30Z");
        ObjectNode job = (ObjectNode) root.path("job");
        job.put("company", "Synthetic Co").put("title", "Synthetic Engineer")
                .put("source", source).put("applicationPlatform", source)
                .put("externalId", externalId).put("jobUrl", jobUrl)
                .put("location", "Remote").put("workModel", "REMOTE")
                .put("seniority", "MID_LEVEL").put("description", "Synthetic job description");
        job.withArray("responsibilities").add("Build services");
        job.withArray("requiredQualifications").add("Java 21");
        job.withArray("preferredQualifications").add("Spring Boot");
        job.withArray("benefits").add("Health");

        ObjectNode analysis = (ObjectNode) root.path("analysis");
        analysis.put("recommendedResumeId", "01").put("recommendApplication", true)
                .put("applicationPriority", "HIGH");
        ((ObjectNode) analysis.at("/resumeScores/0")).put("score", 88);

        ObjectNode application = (ObjectNode) root.path("application");
        application.put("status", status).put("confirmedByUser", confirmed).put("simulated", false);
        if (usedResumeId != null) {
            application.put("usedResumeId", usedResumeId);
        } else {
            application.putNull("usedResumeId");
        }
        return root;
    }
}
