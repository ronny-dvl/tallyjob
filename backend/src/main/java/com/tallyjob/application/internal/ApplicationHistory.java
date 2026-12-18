package com.tallyjob.application.internal;

import jakarta.persistence.*;
import com.tallyjob.shared.persistence.TenantEntity;
import java.util.Objects;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.LocalDate;
import org.hibernate.annotations.Immutable;

@Entity
@Table(name = "application_history")
@Immutable
public class ApplicationHistory extends TenantEntity {

    @Column(name = "application_id", nullable = false, updatable = false)
    private UUID applicationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, columnDefinition = "text")
    private HistoryEventType eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, columnDefinition = "text")
    private ApplicationStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false, columnDefinition = "text")
    private ApplicationStatus toStatus;

    @Column(name = "effective_on", updatable = false)
    private LocalDate effectiveOn;

    @Enumerated(EnumType.STRING)
    @Column(name = "recorded_by", nullable = false, updatable = false, columnDefinition = "text")
    private HistoryRecordedBy recordedBy;

    @Column(name = "import_item_id", updatable = false)
    private UUID importItemId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "changes", nullable = false, updatable = false, columnDefinition = "jsonb")
    private JsonNode changes;

    protected ApplicationHistory() {}

    public ApplicationHistory(UUID userId, UUID applicationId, HistoryEventType eventType,
            ApplicationStatus fromStatus, ApplicationStatus toStatus, LocalDate effectiveOn,
            HistoryRecordedBy recordedBy, UUID importItemId, JsonNode changes) {
        super(userId);
        this.applicationId = Objects.requireNonNull(applicationId, "applicationId");
        this.eventType = Objects.requireNonNull(eventType, "eventType");
        this.fromStatus = fromStatus;
        this.toStatus = Objects.requireNonNull(toStatus, "toStatus");
        this.effectiveOn = effectiveOn;
        this.recordedBy = Objects.requireNonNull(recordedBy, "recordedBy");
        this.importItemId = importItemId;
        this.changes = Objects.requireNonNull(changes, "changes").deepCopy();
    }

    public UUID getApplicationId() { return applicationId; }

    public HistoryEventType getEventType() { return eventType; }

    public ApplicationStatus getFromStatus() { return fromStatus; }

    public ApplicationStatus getToStatus() { return toStatus; }

    public LocalDate getEffectiveOn() { return effectiveOn; }

    public HistoryRecordedBy getRecordedBy() { return recordedBy; }

    public UUID getImportItemId() { return importItemId; }

    public JsonNode getChanges() { return changes == null ? null : changes.deepCopy(); }
}
