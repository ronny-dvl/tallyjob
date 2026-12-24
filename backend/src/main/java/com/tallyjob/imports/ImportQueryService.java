package com.tallyjob.imports;

import com.fasterxml.jackson.databind.JsonNode;
import com.tallyjob.imports.internal.ContractType;
import com.tallyjob.imports.internal.ImportBatch;
import com.tallyjob.imports.internal.ImportBatchRepository;
import com.tallyjob.imports.internal.ImportItem;
import com.tallyjob.imports.internal.ImportItemRepository;
import com.tallyjob.imports.internal.ImportItemStatus;
import com.tallyjob.shared.web.BadRequestException;
import com.tallyjob.shared.web.PageResponse;
import com.tallyjob.shared.web.ResourceNotFoundException;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public read-only query facade for import batches, items, and review queue. */
@Service
public class ImportQueryService {
    private static final int MAX_PAGE_SIZE = 100;

    public record ItemStatusCounts(
            int total,
            int imported,
            int duplicate,
            int simulated,
            int review,
            int invalid,
            int failed,
            int pending
    ) {}

    public record BatchSummary(
            UUID id,
            String status,
            String contractType,
            String schemaVersion,
            String externalBatchId,
            String sourceFilename,
            Instant createdAt,
            Instant processedAt,
            ItemStatusCounts counts
    ) {}

    public record ItemSummary(
            UUID id,
            int itemNumber,
            String status,
            String declaredStatus,
            Boolean simulated,
            JsonNode validationErrors,
            JsonNode reviewReasons,
            UUID jobId,
            UUID applicationId,
            UUID duplicateOfItemId,
            Instant processedAt
    ) {}

    public record BatchDetail(
            UUID id,
            String status,
            String contractType,
            String schemaVersion,
            String externalBatchId,
            String sourceFilename,
            Instant exportedAt,
            Boolean envelopeValid,
            JsonNode validationErrors,
            Instant createdAt,
            Instant processedAt,
            List<ItemSummary> items
    ) {}

    public record ReviewItemSummary(
            UUID id,
            UUID batchId,
            int itemNumber,
            String declaredStatus,
            JsonNode reviewReasons,
            UUID jobId,
            UUID applicationId,
            String company,
            String title,
            Instant createdAt,
            Instant processedAt
    ) {}

    private final ImportBatchRepository batches;
    private final ImportItemRepository items;

    public ImportQueryService(ImportBatchRepository batches, ImportItemRepository items) {
        this.batches = batches;
        this.items = items;
    }

    @Transactional(readOnly = true)
    public void requireBatchExists(UUID userId, UUID batchId) {
        batches.findByUserIdAndId(userId, batchId)
                .orElseThrow(() -> new ResourceNotFoundException("Import batch not found"));
    }

    @Transactional(readOnly = true)
    public boolean isEligibleForProcessing(UUID userId, UUID batchId) {
        ImportBatch batch = batches.findByUserIdAndId(userId, batchId)
                .orElseThrow(() -> new ResourceNotFoundException("Import batch not found"));
        return Boolean.TRUE.equals(batch.getEnvelopeValid())
                && batch.getContractType() != ContractType.UNKNOWN
                && batch.getContractType() != ContractType.LEGACY;
    }

    @Transactional(readOnly = true)
    public BatchSummary getBatchSummary(UUID userId, UUID batchId) {
        ImportBatch batch = batches.findByUserIdAndId(userId, batchId)
                .orElseThrow(() -> new ResourceNotFoundException("Import batch not found"));
        Map<UUID, ItemStatusCounts> countsMap = loadCounts(userId, List.of(batchId));
        return toBatchSummary(batch, countsMap.getOrDefault(batchId, emptyCounts()));
    }

    @Transactional(readOnly = true)
    public PageResponse<BatchSummary> listBatches(UUID userId, int page, int size) {
        validatePage(page, size);
        Page<ImportBatch> result = batches.findAllByUserIdOrderByCreatedAtDescIdDesc(
                userId, PageRequest.of(page, size));
        List<UUID> batchIds = result.getContent().stream().map(ImportBatch::getId).toList();
        Map<UUID, ItemStatusCounts> countsMap = loadCounts(userId, batchIds);
        List<BatchSummary> content = result.getContent().stream()
                .map(batch -> toBatchSummary(batch, countsMap.getOrDefault(batch.getId(), emptyCounts())))
                .toList();
        return new PageResponse<>(content, result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public BatchDetail getBatchDetail(UUID userId, UUID batchId) {
        ImportBatch batch = batches.findByUserIdAndId(userId, batchId)
                .orElseThrow(() -> new ResourceNotFoundException("Import batch not found"));
        List<ItemSummary> itemSummaries = items
                .findAllByUserIdAndBatchIdOrderByItemNumberAsc(userId, batchId)
                .stream()
                .map(ImportQueryService::toItemSummary)
                .toList();
        return new BatchDetail(
                batch.getId(),
                batch.getStatus().name(),
                batch.getContractType().name(),
                batch.getSchemaVersion(),
                batch.getExternalBatchId(),
                batch.getSourceFilename(),
                batch.getExportedAt(),
                batch.getEnvelopeValid(),
                batch.getValidationErrors(),
                batch.getCreatedAt(),
                batch.getProcessedAt(),
                itemSummaries
        );
    }

    @Transactional(readOnly = true)
    public PageResponse<ReviewItemSummary> listReviewItems(UUID userId, int page, int size) {
        validatePage(page, size);
        Page<ImportItem> result = items.findAllByUserIdAndStatusOrderByCreatedAtDescIdDesc(
                userId, ImportItemStatus.REVIEW, PageRequest.of(page, size));
        List<ReviewItemSummary> content = result.getContent().stream()
                .map(ImportQueryService::toReviewItemSummary)
                .toList();
        return new PageResponse<>(content, result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    private Map<UUID, ItemStatusCounts> loadCounts(UUID userId, Collection<UUID> batchIds) {
        if (batchIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, EnumMap<ImportItemStatus, Integer>> raw = new HashMap<>();
        for (Object[] row : items.countStatusesByBatchIds(userId, batchIds)) {
            UUID batchId = (UUID) row[0];
            ImportItemStatus status = (ImportItemStatus) row[1];
            int count = Math.toIntExact((Long) row[2]);
            raw.computeIfAbsent(batchId, ignored -> new EnumMap<>(ImportItemStatus.class))
                    .put(status, count);
        }
        Map<UUID, ItemStatusCounts> counts = new HashMap<>();
        for (var entry : raw.entrySet()) {
            EnumMap<ImportItemStatus, Integer> byStatus = entry.getValue();
            int imported = byStatus.getOrDefault(ImportItemStatus.IMPORTED, 0);
            int duplicate = byStatus.getOrDefault(ImportItemStatus.DUPLICATE, 0);
            int simulated = byStatus.getOrDefault(ImportItemStatus.SIMULATED, 0);
            int review = byStatus.getOrDefault(ImportItemStatus.REVIEW, 0);
            int invalid = byStatus.getOrDefault(ImportItemStatus.INVALID, 0);
            int failed = byStatus.getOrDefault(ImportItemStatus.FAILED, 0);
            int pending = byStatus.getOrDefault(ImportItemStatus.PENDING, 0);
            int total = imported + duplicate + simulated + review + invalid + failed + pending;
            counts.put(entry.getKey(),
                    new ItemStatusCounts(total, imported, duplicate, simulated, review, invalid, failed, pending));
        }
        return counts;
    }

    private static BatchSummary toBatchSummary(ImportBatch batch, ItemStatusCounts counts) {
        return new BatchSummary(
                batch.getId(),
                batch.getStatus().name(),
                batch.getContractType().name(),
                batch.getSchemaVersion(),
                batch.getExternalBatchId(),
                batch.getSourceFilename(),
                batch.getCreatedAt(),
                batch.getProcessedAt(),
                counts
        );
    }

    private static ItemSummary toItemSummary(ImportItem item) {
        return new ItemSummary(
                item.getId(),
                item.getItemNumber(),
                item.getStatus().name(),
                item.getDeclaredStatus(),
                item.getSimulated(),
                item.getValidationErrors(),
                item.getReviewReasons(),
                item.getJobId(),
                item.getApplicationId(),
                item.getDuplicateOfItemId(),
                item.getProcessedAt()
        );
    }

    private static ReviewItemSummary toReviewItemSummary(ImportItem item) {
        JsonNode payload = item.getPayload();
        String company = extractText(payload, "company", "job");
        String title = extractText(payload, "title", "job");
        return new ReviewItemSummary(
                item.getId(),
                item.getBatchId(),
                item.getItemNumber(),
                item.getDeclaredStatus(),
                item.getReviewReasons(),
                item.getJobId(),
                item.getApplicationId(),
                company,
                title,
                item.getCreatedAt(),
                item.getProcessedAt()
        );
    }

    private static String extractText(JsonNode payload, String field, String nestedObject) {
        if (payload == null || !payload.isObject()) {
            return null;
        }
        JsonNode direct = payload.get(field);
        if (direct != null && direct.isTextual()) {
            return direct.textValue();
        }
        JsonNode nested = payload.path(nestedObject).get(field);
        if (nested != null && nested.isTextual()) {
            return nested.textValue();
        }
        return null;
    }

    private static ItemStatusCounts emptyCounts() {
        return new ItemStatusCounts(0, 0, 0, 0, 0, 0, 0, 0);
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("Invalid pagination parameters (page >= 0, 1 <= size <= 100)");
        }
    }
}
