package com.tallyjob.imports.internal;

import jakarta.persistence.*;
import com.tallyjob.shared.persistence.MutableTenantEntity;
import java.util.Objects;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.time.Instant;

@Entity
@Table(name = "import_items")
public class ImportItem extends MutableTenantEntity {

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "item_number", nullable = false, updatable = false)
    private int itemNumber;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, updatable = false, columnDefinition = "jsonb")
    private JsonNode payload;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "normalized_payload", columnDefinition = "jsonb")
    private JsonNode normalizedPayload;

    @Column(name = "effect_key", nullable = false, updatable = false, columnDefinition = "text")
    private String effectKey;

    @Column(name = "simulated", updatable = false)
    private Boolean simulated;

    @Column(name = "declared_status", updatable = false, columnDefinition = "text")
    private String declaredStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, columnDefinition = "text")
    private ImportItemStatus status = ImportItemStatus.PENDING;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "validation_errors", nullable = false, columnDefinition = "jsonb")
    private JsonNode validationErrors = JsonNodeFactory.instance.arrayNode();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "review_reasons", nullable = false, columnDefinition = "jsonb")
    private JsonNode reviewReasons = JsonNodeFactory.instance.arrayNode();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "resolution", columnDefinition = "jsonb")
    private JsonNode resolution;

    @Column(name = "job_id")
    private UUID jobId;

    @Column(name = "application_id")
    private UUID applicationId;

    @Column(name = "duplicate_of_item_id")
    private UUID duplicateOfItemId;

    @Column(name = "processed_at")
    private Instant processedAt;

    protected ImportItem() {}

    public ImportItem(UUID userId, UUID batchId, int itemNumber, JsonNode payload,
            String effectKey, Boolean simulated, String declaredStatus) {
        super(userId);
        this.batchId = Objects.requireNonNull(batchId, "batchId");
        this.itemNumber = itemNumber;
        this.payload = Objects.requireNonNull(payload, "payload").deepCopy();
        this.effectKey = Objects.requireNonNull(effectKey, "effectKey");
        this.simulated = simulated;
        this.declaredStatus = declaredStatus;
    }

    public UUID getBatchId() { return batchId; }

    public int getItemNumber() { return itemNumber; }

    public JsonNode getPayload() { return payload == null ? null : payload.deepCopy(); }

    public JsonNode getNormalizedPayload() { return normalizedPayload; }
    public void setNormalizedPayload(JsonNode normalizedPayload) { this.normalizedPayload = normalizedPayload; }

    public String getEffectKey() { return effectKey; }

    public Boolean getSimulated() { return simulated; }

    public String getDeclaredStatus() { return declaredStatus; }

    public ImportItemStatus getStatus() { return status; }
    public void setStatus(ImportItemStatus status) { this.status = status; }

    public JsonNode getValidationErrors() { return validationErrors; }
    public void setValidationErrors(JsonNode validationErrors) { this.validationErrors = validationErrors; }

    public JsonNode getReviewReasons() { return reviewReasons; }
    public void setReviewReasons(JsonNode reviewReasons) { this.reviewReasons = reviewReasons; }

    public JsonNode getResolution() { return resolution; }
    public void setResolution(JsonNode resolution) { this.resolution = resolution; }

    public UUID getJobId() { return jobId; }
    public void setJobId(UUID jobId) { this.jobId = jobId; }

    public UUID getApplicationId() { return applicationId; }
    public void setApplicationId(UUID applicationId) { this.applicationId = applicationId; }

    public UUID getDuplicateOfItemId() { return duplicateOfItemId; }
    public void setDuplicateOfItemId(UUID duplicateOfItemId) { this.duplicateOfItemId = duplicateOfItemId; }

    public Instant getProcessedAt() { return processedAt; }
    public void setProcessedAt(Instant processedAt) { this.processedAt = processedAt; }
}
