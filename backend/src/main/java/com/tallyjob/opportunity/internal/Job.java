package com.tallyjob.opportunity.internal;

import jakarta.persistence.*;
import com.tallyjob.shared.persistence.MutableTenantEntity;
import java.util.*;
import com.tallyjob.shared.domain.Platform;
import java.time.LocalDate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import com.fasterxml.jackson.databind.JsonNode;

@Entity
@Table(name = "jobs")
public class Job extends MutableTenantEntity {

    @Column(name = "company", columnDefinition = "text")
    private String company;

    @Column(name = "title", columnDefinition = "text")
    private String title;

    @Column(name = "location", columnDefinition = "text")
    private String location;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_platform", nullable = false, columnDefinition = "text")
    private Platform sourcePlatform = Platform.UNKNOWN;

    @Column(name = "external_id", columnDefinition = "text")
    private String externalId;

    @Column(name = "job_url", columnDefinition = "text")
    private String jobUrl;

    @Column(name = "canonical_url", columnDefinition = "text")
    private String canonicalUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "work_model", nullable = false, columnDefinition = "text")
    private WorkModel workModel = WorkModel.UNKNOWN;

    @Enumerated(EnumType.STRING)
    @Column(name = "seniority", nullable = false, columnDefinition = "text")
    private Seniority seniority = Seniority.UNKNOWN;

    @Column(name = "employment_type", columnDefinition = "text")
    private String employmentType;

    @Column(name = "work_schedule", columnDefinition = "text")
    private String workSchedule;

    @Column(name = "posted_on")
    private LocalDate postedOn;

    @Column(name = "posted_at_relative", columnDefinition = "text")
    private String postedAtRelative;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "salary", columnDefinition = "jsonb")
    private JsonNode salary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "responsibilities", nullable = false, columnDefinition = "jsonb")
    private List<String> responsibilities = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "required_qualifications", nullable = false, columnDefinition = "jsonb")
    private List<String> requiredQualifications = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "preferred_qualifications", nullable = false, columnDefinition = "jsonb")
    private List<String> preferredQualifications = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "benefits", nullable = false, columnDefinition = "jsonb")
    private List<String> benefits = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "disposition", columnDefinition = "text")
    private JobDisposition disposition;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "field_sources", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> fieldSources = new LinkedHashMap<>();

    protected Job() {}

    public Job(UUID userId) { super(userId); }

    public String getCompany() { return company; }
    public void setCompany(String company) { this.company = company; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public Platform getSourcePlatform() { return sourcePlatform; }
    public void setSourcePlatform(Platform sourcePlatform) { this.sourcePlatform = sourcePlatform; }

    public String getExternalId() { return externalId; }
    public void setExternalId(String externalId) { this.externalId = externalId; }

    public String getJobUrl() { return jobUrl; }
    public void setJobUrl(String jobUrl) { this.jobUrl = jobUrl; }

    public String getCanonicalUrl() { return canonicalUrl; }
    public void setCanonicalUrl(String canonicalUrl) { this.canonicalUrl = canonicalUrl; }

    public WorkModel getWorkModel() { return workModel; }
    public void setWorkModel(WorkModel workModel) { this.workModel = workModel; }

    public Seniority getSeniority() { return seniority; }
    public void setSeniority(Seniority seniority) { this.seniority = seniority; }

    public String getEmploymentType() { return employmentType; }
    public void setEmploymentType(String employmentType) { this.employmentType = employmentType; }

    public String getWorkSchedule() { return workSchedule; }
    public void setWorkSchedule(String workSchedule) { this.workSchedule = workSchedule; }

    public LocalDate getPostedOn() { return postedOn; }
    public void setPostedOn(LocalDate postedOn) { this.postedOn = postedOn; }

    public String getPostedAtRelative() { return postedAtRelative; }
    public void setPostedAtRelative(String postedAtRelative) { this.postedAtRelative = postedAtRelative; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public JsonNode getSalary() { return salary; }
    public void setSalary(JsonNode salary) { this.salary = salary; }

    public List<String> getResponsibilities() { return responsibilities; }
    public void setResponsibilities(List<String> responsibilities) { this.responsibilities = responsibilities; }

    public List<String> getRequiredQualifications() { return requiredQualifications; }
    public void setRequiredQualifications(List<String> requiredQualifications) { this.requiredQualifications = requiredQualifications; }

    public List<String> getPreferredQualifications() { return preferredQualifications; }
    public void setPreferredQualifications(List<String> preferredQualifications) { this.preferredQualifications = preferredQualifications; }

    public List<String> getBenefits() { return benefits; }
    public void setBenefits(List<String> benefits) { this.benefits = benefits; }

    public JobDisposition getDisposition() { return disposition; }
    public void setDisposition(JobDisposition disposition) { this.disposition = disposition; }

    public Map<String, Object> getFieldSources() { return fieldSources; }
    public void setFieldSources(Map<String, Object> fieldSources) { this.fieldSources = fieldSources; }
}
