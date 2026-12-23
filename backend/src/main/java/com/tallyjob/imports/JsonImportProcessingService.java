package com.tallyjob.imports;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.tallyjob.analysis.AnalysisCatalog;
import com.tallyjob.application.ApplicationCatalog;
import com.tallyjob.curriculum.CurriculumCatalog;
import com.tallyjob.identity.UserDirectory;
import com.tallyjob.imports.internal.ContractType;
import com.tallyjob.imports.internal.ImportBatch;
import com.tallyjob.imports.internal.ImportBatchRepository;
import com.tallyjob.imports.internal.ImportBatchStatus;
import com.tallyjob.imports.internal.ImportBatchStatusAggregator;
import com.tallyjob.imports.internal.ImportItem;
import com.tallyjob.imports.internal.ImportItemRepository;
import com.tallyjob.imports.internal.ImportItemStatus;
import com.tallyjob.imports.internal.ImportPayloadMapper;
import com.tallyjob.opportunity.JobCatalog;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Module entry point that applies eligible {@link ImportItem}s into domain modules in isolated transactions. */
@Service
public class JsonImportProcessingService {
    public record ProcessResult(
            UUID batchId,
            String status,
            int processedCount,
            int importedCount,
            int duplicateCount,
            int simulatedCount,
            int reviewCount,
            int invalidCount,
            int failedCount
    ) {}

    private record BatchPlan(ContractType contractType, List<UUID> pendingItemIds, ProcessResult finalizedResult) {}
    private record ItemOutcome(boolean review, String reviewCode, String reviewPath) {
        static ItemOutcome ok() {
            return new ItemOutcome(false, null, null);
        }

        static ItemOutcome review(String code, String path) {
            return new ItemOutcome(true, code, path);
        }
    }

    private final UserDirectory users;
    private final ImportBatchRepository batches;
    private final ImportItemRepository items;
    private final JobCatalog jobs;
    private final ApplicationCatalog applications;
    private final AnalysisCatalog analyses;
    private final CurriculumCatalog curriculum;
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate requiresNew;

    public JsonImportProcessingService(
            UserDirectory users,
            ImportBatchRepository batches,
            ImportItemRepository items,
            JobCatalog jobs,
            ApplicationCatalog applications,
            AnalysisCatalog analyses,
            CurriculumCatalog curriculum,
            EntityManager em,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager
    ) {
        this.users = users;
        this.batches = batches;
        this.items = items;
        this.jobs = jobs;
        this.applications = applications;
        this.analyses = analyses;
        this.curriculum = curriculum;
        this.em = em;
        this.jdbc = jdbc;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public ProcessResult processBatch(UUID userId, UUID batchId) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(batchId, "batchId");

        BatchPlan plan = requiresNew.execute(tx -> startBatch(userId, batchId));
        if (plan == null) {
            throw new IllegalStateException("Failed to initialize import batch processing");
        }
        if (plan.finalizedResult() != null) {
            return plan.finalizedResult();
        }

        for (UUID itemId : plan.pendingItemIds()) {
            try {
                ItemOutcome outcome = requiresNew.execute(tx -> {
                    acquireOwnerLock(userId);
                    ImportItem item = items.findByUserIdAndId(userId, itemId)
                            .orElseThrow(() -> new IllegalStateException("Import item not found for owner"));
                    if (item.getStatus() != ImportItemStatus.PENDING) {
                        return ItemOutcome.ok();
                    }

                    JsonNode payload = item.getPayload();
                    Boolean simulated = resolveSimulated(item, payload, plan.contractType());
                    if (Boolean.TRUE.equals(simulated)) {
                        item.setStatus(ImportItemStatus.SIMULATED);
                        item.setProcessedAt(Instant.now());
                        items.save(item);
                        em.flush();
                        return ItemOutcome.ok();
                    }
                    if (simulated == null) {
                        tx.setRollbackOnly();
                        return ItemOutcome.review("SIMULATION_FLAG_MISSING", "$");
                    }

                    Optional<ImportItem> alreadyImported = items
                            .findFirstByUserIdAndEffectKeyAndStatusOrderByCreatedAtAscIdAsc(
                                    userId, item.getEffectKey(), ImportItemStatus.IMPORTED
                            );
                    if (alreadyImported.isPresent() && !alreadyImported.get().getId().equals(item.getId())) {
                        item.setStatus(ImportItemStatus.DUPLICATE);
                        item.setDuplicateOfItemId(alreadyImported.get().getId());
                        item.setProcessedAt(Instant.now());
                        items.save(item);
                        em.flush();
                        return ItemOutcome.ok();
                    }

                    if (isUnconfirmed(plan.contractType(), payload, item.getDeclaredStatus())) {
                        tx.setRollbackOnly();
                        String path = plan.contractType() == ContractType.MUSE_OPERATIONAL
                                ? "$.confirmedByUser" : "$.application.confirmedByUser";
                        return ItemOutcome.review("UNCONFIRMED_APPLICATION", path);
                    }

                    ImportPayloadMapper.ExtractedFields extracted = ImportPayloadMapper.extract(plan.contractType(), payload);
                    if (extracted.requiresReview()) {
                        tx.setRollbackOnly();
                        return ItemOutcome.review(extracted.review().code(), extracted.review().path());
                    }

                    // 1. Upsert Job -> obtain jobId
                    JobCatalog.UpsertResult jobResult = jobs.upsertForImport(userId, item.getId(), extracted.jobData());
                    if (jobResult.requiresReview()) {
                        tx.setRollbackOnly();
                        return ItemOutcome.review(jobResult.reviewCode(), jobResult.reviewPath());
                    }
                    UUID jobId = jobResult.jobId();

                    // 2. Create/enrich Application (when applicable) or apply SKIPPED disposition
                    ApplicationCatalog.UpsertResult appResult = null;
                    UUID applicationId = null;
                    if (extracted.isApplied()) {
                        CurriculumCatalog.ResolvedResume resolved =
                                curriculum.resolveByExternalRef(userId, extracted.usedResumeExternalRef());
                        ApplicationCatalog.ApplicationImportData appData =
                                ImportPayloadMapper.withResolvedResume(extracted.applicationTemplate(), resolved);
                        appResult = applications.upsertForImport(userId, jobId, item.getId(), appData);
                        if (appResult.conflict()) {
                            tx.setRollbackOnly();
                            return ItemOutcome.review("APPLICATION_CONFLICT", "$");
                        }
                        applicationId = appResult.applicationId();
                    } else if (plan.contractType() == ContractType.CHATGPT_INDIVIDUAL
                            && "SKIPPED".equals(item.getDeclaredStatus())
                            && !applications.existsForJob(userId, jobId)) {
                        jobs.applySkippedDisposition(userId, jobId, item.getId());
                    }

                    // 3. Update ImportItem (job_id, application_id, status = IMPORTED, processed_at) and flush()
                    item.setJobId(jobId);
                    item.setApplicationId(applicationId);
                    item.setStatus(ImportItemStatus.IMPORTED);
                    item.setProcessedAt(Instant.now());
                    items.save(item);
                    em.flush();

                    // 4. Insert JobAnalysis and/or ApplicationHistory referencing the already-linked IMPORTED item
                    if (plan.contractType() == ContractType.CHATGPT_INDIVIDUAL && extracted.analysisTemplate() != null) {
                        CurriculumCatalog.ResolvedResume resolved =
                                curriculum.resolveByExternalRef(userId, extracted.recommendedResumeExternalRef());
                        AnalysisCatalog.AnalysisImportData analysisData =
                                ImportPayloadMapper.withResolvedResume(extracted.analysisTemplate(), resolved);
                        analyses.recordForImport(userId, jobId, item.getId(), analysisData);
                    }
                    if (appResult != null && applicationId != null) {
                        applications.recordImportHistory(
                                userId,
                                applicationId,
                                item.getId(),
                                appResult.created(),
                                appResult.statusBefore(),
                                appResult.statusAfter(),
                                appResult.effectiveOn(),
                                appResult.changes()
                        );
                    }
                    return ItemOutcome.ok();
                });

                if (outcome != null && outcome.review()) {
                    markItemForReview(userId, itemId, outcome.reviewCode(), outcome.reviewPath());
                }
            } catch (RuntimeException failure) {
                markItemFailed(userId, itemId);
            }
        }

        return finalizeBatch(userId, batchId, plan.pendingItemIds().size());
    }

    private BatchPlan startBatch(UUID userId, UUID batchId) {
        users.requireExistingUser(userId);
        acquireOwnerLock(userId);
        ImportBatch batch = batches.findByUserIdAndId(userId, batchId)
                .orElseThrow(() -> new IllegalArgumentException("Import batch not found for owner"));
        if (!Boolean.TRUE.equals(batch.getEnvelopeValid())
                || batch.getContractType() == ContractType.UNKNOWN
                || batch.getContractType() == ContractType.LEGACY) {
            throw new IllegalStateException("Import batch is not eligible for processing");
        }
        List<ImportItem> allItems = items.findAllByUserIdAndBatchIdOrderByItemNumberAsc(userId, batchId);
        List<UUID> pendingIds = new ArrayList<>();
        for (ImportItem item : allItems) {
            if (item.getStatus() == ImportItemStatus.PENDING) {
                pendingIds.add(item.getId());
            }
        }
        if (pendingIds.isEmpty() && isFinalized(batch.getStatus())) {
            List<ImportItemStatus> statuses = allItems.stream().map(ImportItem::getStatus).toList();
            return new BatchPlan(
                    batch.getContractType(),
                    List.of(),
                    buildResult(batchId, batch.getStatus(), statuses, 0)
            );
        }
        batch.setStatus(ImportBatchStatus.PROCESSING);
        batches.save(batch);
        em.flush();
        return new BatchPlan(batch.getContractType(), pendingIds, null);
    }

    private void markItemForReview(UUID userId, UUID itemId, String code, String path) {
        requiresNew.executeWithoutResult(tx -> {
            acquireOwnerLock(userId);
            ImportItem item = items.findByUserIdAndId(userId, itemId).orElseThrow();
            if (item.getStatus() != ImportItemStatus.PENDING) {
                return;
            }
            item.setStatus(ImportItemStatus.REVIEW);
            ArrayNode reasons = copyReasons(item.getReviewReasons());
            reasons.addObject().put("code", code).put("path", path);
            item.setReviewReasons(reasons);
            item.setProcessedAt(Instant.now());
            items.save(item);
            em.flush();
        });
    }

    private void markItemFailed(UUID userId, UUID itemId) {
        requiresNew.executeWithoutResult(tx -> {
            acquireOwnerLock(userId);
            ImportItem item = items.findByUserIdAndId(userId, itemId).orElseThrow();
            if (item.getStatus() != ImportItemStatus.PENDING) {
                return;
            }
            item.setStatus(ImportItemStatus.FAILED);
            item.setProcessedAt(Instant.now());
            items.save(item);
            em.flush();
        });
    }

    private ProcessResult finalizeBatch(UUID userId, UUID batchId, int processedCount) {
        return requiresNew.execute(tx -> {
            acquireOwnerLock(userId);
            ImportBatch batch = batches.findByUserIdAndId(userId, batchId).orElseThrow();
            List<ImportItem> allItems = items.findAllByUserIdAndBatchIdOrderByItemNumberAsc(userId, batchId);
            List<ImportItemStatus> statuses = allItems.stream().map(ImportItem::getStatus).toList();
            ImportBatchStatus finalStatus = ImportBatchStatusAggregator.aggregate(statuses);
            batch.setStatus(finalStatus);
            batch.setProcessedAt(Instant.now());
            batches.save(batch);
            em.flush();

            return buildResult(batchId, finalStatus, statuses, processedCount);
        });
    }

    private static boolean isFinalized(ImportBatchStatus status) {
        return status == ImportBatchStatus.COMPLETED
                || status == ImportBatchStatus.PARTIAL
                || status == ImportBatchStatus.REVIEW
                || status == ImportBatchStatus.INVALID;
    }

    private static ProcessResult buildResult(
            UUID batchId,
            ImportBatchStatus status,
            List<ImportItemStatus> statuses,
            int processedCount
    ) {
        int imported = count(statuses, ImportItemStatus.IMPORTED);
        int duplicate = count(statuses, ImportItemStatus.DUPLICATE);
        int simulated = count(statuses, ImportItemStatus.SIMULATED);
        int review = count(statuses, ImportItemStatus.REVIEW);
        int invalid = count(statuses, ImportItemStatus.INVALID);
        int failed = count(statuses, ImportItemStatus.FAILED);
        return new ProcessResult(
                batchId,
                status.name(),
                processedCount,
                imported,
                duplicate,
                simulated,
                review,
                invalid,
                failed
        );
    }

    private void acquireOwnerLock(UUID userId) {
        long lockKey = userId.getMostSignificantBits() ^ userId.getLeastSignificantBits();
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            try (var statement = connection.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                statement.setLong(1, lockKey);
                statement.execute();
            }
            return null;
        });
    }

    private static Boolean resolveSimulated(ImportItem item, JsonNode payload, ContractType type) {
        if (item.getSimulated() != null) {
            return item.getSimulated();
        }
        JsonNode appNode = type == ContractType.CHATGPT_INDIVIDUAL ? payload.path("application") : payload;
        JsonNode simNode = appNode.path("simulated");
        return simNode.isBoolean() ? simNode.booleanValue() : null;
    }

    private static boolean isUnconfirmed(ContractType type, JsonNode payload, String declaredStatus) {
        if (type == ContractType.MUSE_OPERATIONAL) {
            return !payload.path("confirmedByUser").asBoolean(false);
        }
        if (type == ContractType.CHATGPT_INDIVIDUAL && "APPLIED".equals(declaredStatus)) {
            return !payload.path("application").path("confirmedByUser").asBoolean(false);
        }
        return false;
    }

    private static ArrayNode copyReasons(JsonNode existing) {
        if (existing != null && existing.isArray()) {
            return ((ArrayNode) existing).deepCopy();
        }
        return JsonNodeFactory.instance.arrayNode();
    }

    private static int count(List<ImportItemStatus> statuses, ImportItemStatus target) {
        int total = 0;
        for (ImportItemStatus status : statuses) {
            if (status == target) {
                total++;
            }
        }
        return total;
    }
}
