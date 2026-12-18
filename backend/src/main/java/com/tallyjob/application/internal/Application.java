package com.tallyjob.application.internal;

import jakarta.persistence.*;
import com.tallyjob.shared.persistence.MutableTenantEntity;
import java.util.*;
import com.tallyjob.shared.domain.Platform;
import java.time.LocalDate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "applications")
public class Application extends MutableTenantEntity {

    @Column(name = "job_id", nullable = false, updatable = false)
    private UUID jobId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, columnDefinition = "text")
    private ApplicationStatus status = ApplicationStatus.APPLIED;

    @Enumerated(EnumType.STRING)
    @Column(name = "application_platform", nullable = false, columnDefinition = "text")
    private Platform applicationPlatform = Platform.UNKNOWN;

    @Column(name = "external_application_id", columnDefinition = "text")
    private String externalApplicationId;

    @Column(name = "application_url", columnDefinition = "text")
    private String applicationUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "assisted_ai_provider", nullable = false, columnDefinition = "text")
    private AiProvider assistedAiProvider = AiProvider.UNKNOWN;

    @Enumerated(EnumType.STRING)
    @Column(name = "application_actor", columnDefinition = "text")
    private ApplicationActor applicationActor;

    @Column(name = "used_resume_external_ref", columnDefinition = "text")
    private String usedResumeExternalRef;

    @Column(name = "used_resume_id")
    private UUID usedResumeId;

    @Column(name = "used_resume_version_id")
    private UUID usedResumeVersionId;

    @Column(name = "applied_on")
    private LocalDate appliedOn;

    @Column(name = "confirmed_by_user", nullable = false)
    private boolean confirmedByUser;

    @Column(name = "simulated", nullable = false)
    private boolean simulated;

    @Column(name = "confirmation_evidence", columnDefinition = "text")
    private String confirmationEvidence;

    @Column(name = "salary_expectation")
    private Long salaryExpectation;

    @Column(name = "currency", columnDefinition = "text")
    private String currency;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "field_sources", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> fieldSources = new LinkedHashMap<>();

    protected Application() {}

    public Application(UUID userId, UUID jobId, boolean confirmedByUser, boolean simulated) {
        super(userId);
        this.jobId = Objects.requireNonNull(jobId, "jobId");
        this.confirmedByUser = confirmedByUser;
        this.simulated = simulated;
    }

    public UUID getJobId() { return jobId; }

    public ApplicationStatus getStatus() { return status; }
    public void setStatus(ApplicationStatus status) { this.status = status; }

    public Platform getApplicationPlatform() { return applicationPlatform; }
    public void setApplicationPlatform(Platform applicationPlatform) { this.applicationPlatform = applicationPlatform; }

    public String getExternalApplicationId() { return externalApplicationId; }
    public void setExternalApplicationId(String externalApplicationId) { this.externalApplicationId = externalApplicationId; }

    public String getApplicationUrl() { return applicationUrl; }
    public void setApplicationUrl(String applicationUrl) { this.applicationUrl = applicationUrl; }

    public AiProvider getAssistedAiProvider() { return assistedAiProvider; }
    public void setAssistedAiProvider(AiProvider assistedAiProvider) { this.assistedAiProvider = assistedAiProvider; }

    public ApplicationActor getApplicationActor() { return applicationActor; }
    public void setApplicationActor(ApplicationActor applicationActor) { this.applicationActor = applicationActor; }

    public String getUsedResumeExternalRef() { return usedResumeExternalRef; }
    public void setUsedResumeExternalRef(String usedResumeExternalRef) { this.usedResumeExternalRef = usedResumeExternalRef; }

    public UUID getUsedResumeId() { return usedResumeId; }
    public void setUsedResumeId(UUID usedResumeId) { this.usedResumeId = usedResumeId; }

    public UUID getUsedResumeVersionId() { return usedResumeVersionId; }
    public void setUsedResumeVersionId(UUID usedResumeVersionId) { this.usedResumeVersionId = usedResumeVersionId; }

    public LocalDate getAppliedOn() { return appliedOn; }
    public void setAppliedOn(LocalDate appliedOn) { this.appliedOn = appliedOn; }

    public boolean isConfirmedByUser() { return confirmedByUser; }
    public void setConfirmedByUser(boolean confirmedByUser) { this.confirmedByUser = confirmedByUser; }

    public boolean isSimulated() { return simulated; }
    public void setSimulated(boolean simulated) { this.simulated = simulated; }

    public String getConfirmationEvidence() { return confirmationEvidence; }
    public void setConfirmationEvidence(String confirmationEvidence) { this.confirmationEvidence = confirmationEvidence; }

    public Long getSalaryExpectation() { return salaryExpectation; }
    public void setSalaryExpectation(Long salaryExpectation) { this.salaryExpectation = salaryExpectation; }

    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }

    public Map<String, Object> getFieldSources() { return fieldSources; }
    public void setFieldSources(Map<String, Object> fieldSources) { this.fieldSources = fieldSources; }
}
