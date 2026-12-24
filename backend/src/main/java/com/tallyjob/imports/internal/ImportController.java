package com.tallyjob.imports.internal;

import com.tallyjob.identity.CurrentUserProvider;
import com.tallyjob.imports.ImportQueryService;
import com.tallyjob.imports.JsonImportProcessingService;
import com.tallyjob.imports.JsonImportReceptionService;
import com.tallyjob.shared.web.BadRequestException;
import com.tallyjob.shared.web.ConflictException;
import com.tallyjob.shared.web.PageResponse;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Intentionally NOT @Transactional: reception and processing manage their own REQUIRES_NEW transactions. */
@RestController
@RequestMapping("/api/v1/imports")
public class ImportController {
    public record ImportUploadResponse(
            UUID id,
            String status,
            String contractType,
            boolean repeatedFile,
            int processedCount,
            int importedCount,
            int duplicateCount,
            int simulatedCount,
            int reviewCount,
            int invalidCount,
            int failedCount,
            int totalItems,
            String sourceFilename,
            Instant createdAt,
            Instant processedAt
    ) {}

    private final CurrentUserProvider currentUserProvider;
    private final JsonImportReceptionService reception;
    private final JsonImportProcessingService processing;
    private final ImportQueryService queryService;

    public ImportController(
            CurrentUserProvider currentUserProvider,
            JsonImportReceptionService reception,
            JsonImportProcessingService processing,
            ImportQueryService queryService
    ) {
        this.currentUserProvider = currentUserProvider;
        this.reception = reception;
        this.processing = processing;
        this.queryService = queryService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ImportUploadResponse> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(name = "process", defaultValue = "true") boolean process
    ) throws IOException {
        UUID userId = currentUserProvider.requireCurrentUserId();
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Uploaded file must not be empty");
        }
        String filename = file.getOriginalFilename();
        JsonImportReceptionService.Receipt receipt;
        try (InputStream input = file.getInputStream()) {
            receipt = reception.receive(userId, filename, input);
        } catch (IllegalArgumentException oversize) {
            throw new BadRequestException(oversize.getMessage());
        }

        int processedCount = 0;
        if (process && queryService.isEligibleForProcessing(userId, receipt.batchId())) {
            JsonImportProcessingService.ProcessResult result = processing.processBatch(userId, receipt.batchId());
            processedCount = result.processedCount();
        }
        ImportQueryService.BatchSummary summary = queryService.getBatchSummary(userId, receipt.batchId());
        ImportQueryService.ItemStatusCounts counts = summary.counts();
        ImportUploadResponse body = new ImportUploadResponse(
                summary.id(),
                summary.status(),
                summary.contractType(),
                receipt.repeatedFile(),
                processedCount,
                counts.imported(),
                counts.duplicate(),
                counts.simulated(),
                counts.review(),
                counts.invalid(),
                counts.failed(),
                counts.total(),
                summary.sourceFilename(),
                summary.createdAt(),
                summary.processedAt()
        );
        HttpStatus status = receipt.repeatedFile() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(body);
    }

    @PostMapping("/{batchId}/process")
    public JsonImportProcessingService.ProcessResult process(@PathVariable UUID batchId) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        queryService.requireBatchExists(userId, batchId);
        try {
            return processing.processBatch(userId, batchId);
        } catch (IllegalStateException ineligible) {
            throw new ConflictException(ineligible.getMessage());
        }
    }

    @GetMapping
    public PageResponse<ImportQueryService.BatchSummary> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        return queryService.listBatches(userId, page, size);
    }

    @GetMapping("/review")
    public PageResponse<ImportQueryService.ReviewItemSummary> listReview(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        return queryService.listReviewItems(userId, page, size);
    }

    @GetMapping("/{batchId}")
    public ImportQueryService.BatchDetail detail(@PathVariable UUID batchId) {
        UUID userId = currentUserProvider.requireCurrentUserId();
        return queryService.getBatchDetail(userId, batchId);
    }
}
