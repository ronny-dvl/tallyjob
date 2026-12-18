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
@Table(name = "import_batches")
public class ImportBatch extends MutableTenantEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "contract_type", nullable = false, columnDefinition = "text")
    private ContractType contractType;

    @Column(name = "schema_version", columnDefinition = "text")
    private String schemaVersion;

    @Column(name = "external_batch_id", updatable = false, columnDefinition = "text")
    private String externalBatchId;

    @Column(name = "file_sha256", nullable = false, updatable = false, columnDefinition = "text")
    private String fileSha256;

    @Column(name = "source_filename", updatable = false, columnDefinition = "text")
    private String sourceFilename;

    @Column(name = "exported_at", updatable = false)
    private Instant exportedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "envelope", updatable = false, columnDefinition = "jsonb")
    private JsonNode envelope;

    @Column(name = "raw_storage_key", updatable = false, columnDefinition = "text")
    private String rawStorageKey;

    @Column(name = "envelope_valid")
    private Boolean envelopeValid;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, columnDefinition = "text")
    private ImportBatchStatus status = ImportBatchStatus.RECEIVED;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "validation_errors", nullable = false, columnDefinition = "jsonb")
    private JsonNode validationErrors = JsonNodeFactory.instance.arrayNode();

    @Column(name = "processed_at")
    private Instant processedAt;

    protected ImportBatch() {}

    public ImportBatch(UUID userId, ContractType contractType, String schemaVersion,
            String externalBatchId, String fileSha256, String sourceFilename,
            Instant exportedAt, JsonNode envelope, String rawStorageKey) {
        super(userId);
        this.contractType = Objects.requireNonNull(contractType, "contractType");
        this.schemaVersion = schemaVersion;
        this.externalBatchId = externalBatchId;
        this.fileSha256 = Objects.requireNonNull(fileSha256, "fileSha256");
        this.sourceFilename = sourceFilename;
        this.exportedAt = exportedAt;
        this.envelope = envelope == null ? null : envelope.deepCopy();
        this.rawStorageKey = rawStorageKey;
        if (contractType == ContractType.UNKNOWN) status = ImportBatchStatus.REVIEW;
    }

    public ContractType getContractType() { return contractType; }
    public void setContractType(ContractType contractType) { this.contractType = contractType; }

    public String getSchemaVersion() { return schemaVersion; }
    public void setSchemaVersion(String schemaVersion) { this.schemaVersion = schemaVersion; }

    public String getExternalBatchId() { return externalBatchId; }

    public String getFileSha256() { return fileSha256; }

    public String getSourceFilename() { return sourceFilename; }

    public Instant getExportedAt() { return exportedAt; }

    public JsonNode getEnvelope() { return envelope == null ? null : envelope.deepCopy(); }

    public String getRawStorageKey() { return rawStorageKey; }

    public Boolean getEnvelopeValid() { return envelopeValid; }
    public void setEnvelopeValid(Boolean envelopeValid) { this.envelopeValid = envelopeValid; }

    public ImportBatchStatus getStatus() { return status; }
    public void setStatus(ImportBatchStatus status) { this.status = status; }

    public JsonNode getValidationErrors() { return validationErrors; }
    public void setValidationErrors(JsonNode validationErrors) { this.validationErrors = validationErrors; }

    public Instant getProcessedAt() { return processedAt; }
    public void setProcessedAt(Instant processedAt) { this.processedAt = processedAt; }
}
