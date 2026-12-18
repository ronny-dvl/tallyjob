package com.tallyjob;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tallyjob.application.internal.*;
import com.tallyjob.curriculum.internal.*;
import com.tallyjob.identity.internal.User;
import com.tallyjob.opportunity.internal.*;
import com.tallyjob.shared.domain.Platform;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@Testcontainers
class CorePersistenceIT {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired JobRepository jobs;
    @Autowired ResumeRepository resumes;
    @Autowired ResumeVersionRepository versions;
    @Autowired ApplicationRepository applications;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    UUID owner;
    UUID other;

    @BeforeEach
    void syntheticOwners() {
        owner = createUser();
        other = createUser();
    }

    private UUID createUser() {
        User user = new User("synthetic-" + UUID.randomUUID(), null);
        transactions.executeWithoutResult(tx -> em.persist(user));
        return user.getId();
    }

    @Test
    void roundTripsJsonbDatesEnumsAndExplicitResumeVersion() throws Exception {
        Job job = new Job(owner);
        job.setCompany("Synthetic company");
        job.setTitle("Synthetic opportunity");
        job.setSourcePlatform(Platform.LINKEDIN);
        job.setExternalId("synthetic-001");
        job.setJobUrl("https://example.invalid/job/001?tracking=test");
        job.setCanonicalUrl("https://example.invalid/job/001");
        job.setWorkModel(WorkModel.REMOTE);
        job.setSeniority(Seniority.JUNIOR);
        job.setEmploymentType("Unspecified contract");
        job.setWorkSchedule("Unspecified schedule");
        job.setPostedOn(LocalDate.of(2026, 1, 2));
        job.setResponsibilities(List.of("Synthetic responsibility"));
        job.setRequiredQualifications(List.of("Synthetic qualification"));
        job.setPreferredQualifications(List.of("Synthetic preference"));
        job.setBenefits(List.of("Synthetic benefit"));
        job.setSalary(json.readTree("{\"amount\":null,\"note\":\"synthetic\"}"));
        job.setFieldSources(Map.of("title", Map.of("source", "synthetic")));
        job.setDisposition(JobDisposition.SAVED);
        job = jobs.save(job);

        Resume resume = new Resume(owner, "Synthetic resume", "01");
        resume.setResumeType(ResumeType.JAVA_BACKEND);
        resume = resumes.save(resume);
        ResumeVersion version = versions.save(new ResumeVersion(owner, resume.getId(), 7,
                null, null, "Explicit synthetic version"));
        Application application = new Application(owner, job.getId(), true, false);
        application.setApplicationPlatform(Platform.GUPY);
        application.setAssistedAiProvider(AiProvider.OPENAI);
        application.setUsedResumeId(resume.getId());
        application.setUsedResumeVersionId(version.getId());
        application.setUsedResumeExternalRef("01");
        application.setAppliedOn(LocalDate.of(2026, 1, 3));
        application.setSalaryExpectation(1000L);
        application.setCurrency("BRL");
        application.setFieldSources(Map.of("applied_on", Map.of("source", "synthetic")));
        application = applications.save(application);

        Job loaded = jobs.findByUserIdAndId(owner, job.getId()).orElseThrow();
        assertThat(loaded.getSalary()).isEqualTo(job.getSalary());
        assertThat(loaded.getResponsibilities()).containsExactly("Synthetic responsibility");
        assertThat(loaded.getRequiredQualifications()).containsExactly("Synthetic qualification");
        assertThat(loaded.getPreferredQualifications()).containsExactly("Synthetic preference");
        assertThat(loaded.getBenefits()).containsExactly("Synthetic benefit");
        assertThat(loaded.getFieldSources()).isEqualTo(job.getFieldSources());
        assertThat(loaded.getPostedOn()).isEqualTo(LocalDate.of(2026, 1, 2));
        assertThat(loaded.getCreatedAt()).isNotNull().isEqualTo(loaded.getUpdatedAt());
        assertThat(loaded.getSourcePlatform()).isEqualTo(Platform.LINKEDIN);
        assertThat(jdbc.queryForObject("SELECT pg_typeof(salary)::text FROM jobs WHERE id = ?",
                String.class, job.getId())).isEqualTo("jsonb");
        assertThat(jdbc.queryForObject("SELECT salary ->> 'note' FROM jobs WHERE id = ?",
                String.class, job.getId())).isEqualTo("synthetic");
        Application saved = applications.findByUserIdAndJobId(owner, job.getId()).orElseThrow();
        assertThat(saved.getAppliedOn()).isEqualTo(LocalDate.of(2026, 1, 3));
        assertThat(saved.getApplicationActor()).isNull();
        assertThat(saved.getApplicationPlatform()).isEqualTo(Platform.GUPY);
        assertThat(saved.getAssistedAiProvider()).isEqualTo(AiProvider.OPENAI);
        assertThat(saved.getUsedResumeVersionId()).isEqualTo(version.getId());
        assertThat(saved.getFieldSources()).isEqualTo(application.getFieldSources());
        assertThat(versions.findByUserIdAndResumeIdAndVersionNumber(owner, resume.getId(), 7))
                .get().extracting(ResumeVersion::getContentHash, ResumeVersion::getStorageKey)
                .containsExactly(null, null);
    }

    @Test
    void allowsJobsAndApplicationsWithoutAnalysisAndUnknownDatesOrVersions() throws Exception {
        Job job = jobs.save(new Job(owner));
        assertThat(jobs.findByUserIdAndId(owner, job.getId())).isPresent();
        assertThat(applications.findByUserIdAndJobId(owner, job.getId())).isEmpty();
        job.setSalary(json.readTree("\"Negotiable synthetic value\""));
        jobs.save(job);
        assertThat(jobs.findByUserIdAndId(owner, job.getId()).orElseThrow().getSalary().isTextual()).isTrue();
        Application saved = applications.save(new Application(owner, job.getId(), true, false));
        Application loaded = applications.findByUserIdAndId(owner, saved.getId()).orElseThrow();
        assertThat(loaded.getUsedResumeId()).isNull();
        assertThat(loaded.getUsedResumeVersionId()).isNull();
        assertThat(loaded.getAppliedOn()).isNull();
        assertThat(loaded.getApplicationActor()).isNull();
        assertThat(loaded.getAssistedAiProvider()).isEqualTo(AiProvider.UNKNOWN);
        assertThat(loaded.getStatus()).isEqualTo(ApplicationStatus.APPLIED);
        assertThat(loaded.getFieldSources()).isEmpty();
    }

    @Test
    void everyRepositoryReadIsScopedByOwner() {
        Job job = new Job(owner);
        job.setSourcePlatform(Platform.INDEED);
        job.setExternalId("synthetic-lookup");
        job.setCanonicalUrl("https://example.invalid/lookup");
        job = jobs.save(job);
        Resume resume = resumes.save(new Resume(owner, "Synthetic", "01"));
        ResumeVersion version = versions.save(new ResumeVersion(owner, resume.getId(), 1, null, null, null));
        Application app = applications.save(new Application(owner, job.getId(), true, false));
        assertThat(jobs.findByUserIdAndId(other, job.getId())).isEmpty();
        assertThat(resumes.findByUserIdAndId(other, resume.getId())).isEmpty();
        assertThat(versions.findByUserIdAndId(other, version.getId())).isEmpty();
        assertThat(applications.findByUserIdAndId(other, app.getId())).isEmpty();
        assertThat(jobs.findByUserIdAndSourcePlatformAndExternalId(other, Platform.INDEED, "synthetic-lookup")).isEmpty();
        assertThat(jobs.findByUserIdAndSourcePlatformAndCanonicalUrl(other, Platform.INDEED, "https://example.invalid/lookup")).isEmpty();
        assertThat(resumes.findByUserIdAndExternalRef(other, "01")).isEmpty();
        assertThat(versions.findByUserIdAndResumeIdAndVersionNumber(other, resume.getId(), 1)).isEmpty();
        assertThat(applications.findByUserIdAndJobId(other, job.getId())).isEmpty();
        var page = PageRequest.of(0, 10);
        assertThat(jobs.findAllByUserId(other, page)).isEmpty();
        assertThat(resumes.findAllByUserId(other, page)).isEmpty();
        assertThat(versions.findAllByUserId(other, page)).isEmpty();
        assertThat(applications.findAllByUserId(other, page)).isEmpty();
        assertThat(jobs.findAllByUserId(owner, page)).hasSize(1);
        assertThat(resumes.findAllByUserId(owner, page)).hasSize(1);
        assertThat(versions.findAllByUserId(owner, page)).hasSize(1);
        assertThat(applications.findAllByUserId(owner, page)).hasSize(1);
    }

    @Test
    void externalAndCanonicalJobIdentitiesAreUniqueOnlyWithinOwnerAndKnownPlatform() {
        insertJob(owner, "INDEED", "native-1", "https://example.invalid/1");
        expectSqlState("23505", () -> insertJob(owner, "INDEED", "native-1", null));
        expectSqlState("23505", () -> insertJob(owner, "INDEED", "native-2", "https://example.invalid/1"));
        insertJob(other, "INDEED", "native-1", "https://example.invalid/1");
        insertJob(owner, "LINKEDIN", "native-1", "https://example.invalid/1");
        insertJob(owner, "UNKNOWN", "ambiguous", "https://example.invalid/unknown");
        insertJob(owner, "UNKNOWN", "ambiguous", "https://example.invalid/unknown");
        insertJob(owner, "INDEED", null, null);
        insertJob(owner, "INDEED", null, null);
        // Same company/title is deliberately not a uniqueness key.
    }

    @Test
    void resumeReferencesAndVersionNumbersAreScopedAndParentsCannotCrossOwners() {
        UUID resume = insertResume(owner, "01");
        expectSqlState("23505", () -> insertResume(owner, "01"));
        insertResume(other, "01");
        insertResume(owner, null);
        UUID another = insertResume(owner, null);
        insertVersion(owner, resume, 1);
        expectSqlState("23505", () -> insertVersion(owner, resume, 1));
        insertVersion(owner, another, 1);
        expectSqlState("23503", () -> insertVersion(other, resume, 2));
        expectSqlState("23514", () -> insertVersion(owner, resume, 0));
        expectSqlState("23503", () -> insertVersion(owner, UUID.randomUUID(), 1));
    }

    @Test
    void oneApplicationPerUserJobAndCrossOwnerJobIsRejected() {
        UUID job = insertJob(owner, "UNKNOWN", null, null);
        insertApplication(owner, job, null, null, true, false);
        expectSqlState("23505", () -> insertApplication(owner, job, null, null, true, false));
        expectSqlState("23503", () -> insertApplication(other, job, null, null, true, false));
    }

    @Test
    void applicationResumeAndVersionMustBelongToTheSameOwnerAndSameResume() {
        UUID job = insertJob(owner, "UNKNOWN", null, null);
        UUID resume = insertResume(owner, "01");
        UUID another = insertResume(owner, "02");
        UUID foreignResume = insertResume(other, "01");
        UUID version = insertVersion(owner, resume, 1);
        UUID foreignVersion = insertVersion(other, foreignResume, 1);
        expectSqlState("23503", () -> insertApplication(owner, job, foreignResume, null, true, false));
        expectSqlState("23503", () -> insertApplication(owner, job, resume, foreignVersion, true, false));
        expectSqlState("23503", () -> insertApplication(owner, job, another, version, true, false));
        expectSqlState("23514", () -> insertApplication(owner, job, null, version, true, false));
        insertApplication(owner, job, resume, version, true, false);
    }

    @Test
    void checkConstraintsRejectUnconfirmedSimulatedAndInvalidDomainValues() {
        UUID job = insertJob(owner, "UNKNOWN", null, null);
        expectSqlState("23514", () -> insertApplication(owner, job, null, null, false, false));
        expectSqlState("23514", () -> insertApplication(owner, job, null, null, true, true));
        UUID app = insertApplication(owner, job, null, null, true, false);
        for (ApplicationStatus status : ApplicationStatus.values()) {
            jdbc.update("UPDATE applications SET status = ? WHERE id = ?", status.name(), app);
        }
        expectSqlState("23514", () -> jdbc.update("UPDATE applications SET status = 'ANALYZED' WHERE id = ?", app));
        expectSqlState("23514", () -> jdbc.update("UPDATE applications SET assisted_ai_provider = 'INVALID' WHERE id = ?", app));
        expectSqlState("23514", () -> jdbc.update("UPDATE applications SET application_actor = 'OPENAI' WHERE id = ?", app));
        expectSqlState("23514", () -> jdbc.update("UPDATE applications SET salary_expectation = -1 WHERE id = ?", app));
        expectSqlState("23514", () -> jdbc.update("UPDATE applications SET field_sources = '[]'::jsonb WHERE id = ?", app));
        expectSqlState("23514", () -> jdbc.update("UPDATE jobs SET responsibilities = '{}'::jsonb WHERE id = ?", job));
        expectSqlState("23514", () -> jdbc.update("UPDATE jobs SET source_platform = 'INVALID' WHERE id = ?", job));
        expectSqlState("23514", () -> jdbc.update("UPDATE jobs SET work_model = 'INVALID' WHERE id = ?", job));
        expectSqlState("23514", () -> jdbc.update("UPDATE jobs SET seniority = 'INVALID' WHERE id = ?", job));
        expectSqlState("23514", () -> jdbc.update("UPDATE jobs SET disposition = 'APPLIED' WHERE id = ?", job));
    }

    @Test
    void byteLimitsAcceptExactBoundariesAndRejectOverflowWithoutTruncation() {
        for (boolean multibyte : List.of(false, true)) {
            String external = sizedText(255, multibyte);
            UUID job = insertJob(owner, "UNKNOWN", external, null);
            assertThat(jdbc.queryForObject("SELECT external_id FROM jobs WHERE id = ?", String.class, job)).isEqualTo(external);
            expectSqlState("23514", () -> insertJob(owner, "UNKNOWN", external + "a", null));
            String prefix = "https://example.invalid/";
            String canonical = prefix + sizedText(2048 - prefix.length(), multibyte);
            UUID urlJob = insertJob(owner, "UNKNOWN", null, canonical);
            assertThat(jdbc.queryForObject("SELECT canonical_url FROM jobs WHERE id = ?", String.class, urlJob)).isEqualTo(canonical);
            expectSqlState("23514", () -> insertJob(owner, "UNKNOWN", null, canonical + "a"));
            String ref = sizedText(128, multibyte);
            UUID resume = insertResume(owner, ref);
            assertThat(jdbc.queryForObject("SELECT external_ref FROM resumes WHERE id = ?", String.class, resume)).isEqualTo(ref);
            expectSqlState("23514", () -> insertResume(owner, ref + "a"));
            UUID app = insertApplication(owner, job, null, null, true, false);
            jdbc.update("UPDATE applications SET used_resume_external_ref = ? WHERE id = ?", ref, app);
            expectSqlState("23514", () -> jdbc.update("UPDATE applications SET used_resume_external_ref = ? WHERE id = ?", ref + "a", app));
        }
        expectSqlState("23514", () -> insertJob(owner, "UNKNOWN", " ", null));
        expectSqlState("23514", () -> insertJob(owner, "UNKNOWN", null, ""));
        expectSqlState("23514", () -> insertResume(owner, ""));
    }

    @Test
    void foreignKeysRestrictDeletionAndRejectMissingOwners() {
        UUID job = insertJob(owner, "UNKNOWN", null, null);
        UUID resume = insertResume(owner, "01");
        UUID version = insertVersion(owner, resume, 1);
        insertApplication(owner, job, resume, version, true, false);
        expectSqlState("23503", () -> jdbc.update("DELETE FROM users WHERE id = ?", owner));
        expectSqlState("23503", () -> jdbc.update("DELETE FROM jobs WHERE id = ?", job));
        expectSqlState("23503", () -> jdbc.update("DELETE FROM resumes WHERE id = ?", resume));
        expectSqlState("23503", () -> jdbc.update("DELETE FROM resume_versions WHERE id = ?", version));
        expectSqlState("23503", () -> insertJob(UUID.randomUUID(), "UNKNOWN", null, null));
        expectSqlState("23503", () -> insertResume(UUID.randomUUID(), null));
    }

    @Test
    void mutableAggregatesRejectStaleUpdates() {
        Job job = jobs.save(new Job(owner));
        Job firstJob = jobs.findByUserIdAndId(owner, job.getId()).orElseThrow();
        Job staleJob = jobs.findByUserIdAndId(owner, job.getId()).orElseThrow();
        firstJob.setCompany("First synthetic edit");
        jobs.save(firstJob);
        staleJob.setCompany("Stale synthetic edit");
        assertThatThrownBy(() -> jobs.save(staleJob)).isInstanceOf(OptimisticLockingFailureException.class);
        Job updated = jobs.findByUserIdAndId(owner, job.getId()).orElseThrow();
        assertThat(updated.getLockVersion()).isEqualTo(1);
        assertThat(updated.getCreatedAt()).isEqualTo(job.getCreatedAt());
        assertThat(updated.getUpdatedAt()).isAfterOrEqualTo(updated.getCreatedAt());

        Resume resume = resumes.save(new Resume(owner, "Synthetic", null));
        Resume firstResume = resumes.findByUserIdAndId(owner, resume.getId()).orElseThrow();
        Resume staleResume = resumes.findByUserIdAndId(owner, resume.getId()).orElseThrow();
        firstResume.setLabel("Updated synthetic label");
        resumes.save(firstResume);
        staleResume.setLabel("Stale synthetic label");
        assertThatThrownBy(() -> resumes.save(staleResume)).isInstanceOf(OptimisticLockingFailureException.class);

        Application app = applications.save(new Application(owner, job.getId(), true, false));
        Application firstApp = applications.findByUserIdAndId(owner, app.getId()).orElseThrow();
        Application staleApp = applications.findByUserIdAndId(owner, app.getId()).orElseThrow();
        firstApp.setStatus(ApplicationStatus.SCREENING);
        applications.save(firstApp);
        staleApp.setStatus(ApplicationStatus.INTERVIEW);
        assertThatThrownBy(() -> applications.save(staleApp)).isInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    void resumeVersionsAreImmutableThroughJpa() {
        Resume resume = resumes.save(new Resume(owner, "Synthetic", "01"));
        ResumeVersion version = versions.save(new ResumeVersion(owner, resume.getId(), 1, null, null, "Original synthetic description"));
        ReflectionTestUtils.setField(version, "description", "Attempted change");
        versions.save(version);
        assertThat(versions.findByUserIdAndId(owner, version.getId()).orElseThrow().getDescription())
                .isEqualTo("Original synthetic description");
    }

    @Test
    void expectedIdentityAndQueryIndexesExist() {
        List<String> indexes = jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'", String.class);
        assertThat(indexes).contains("uk_jobs_external_identity", "uk_jobs_canonical_identity",
                "ix_jobs_user_created", "ix_jobs_user_work_seniority", "uk_resumes_external_ref",
                "uk_resume_versions_number", "uk_resume_versions_parent", "ix_resume_versions_content",
                "uk_applications_user_job", "uk_applications_job_reference", "ix_applications_status",
                "ix_applications_platform", "ix_applications_resume", "ix_applications_version");
    }

    private UUID insertJob(UUID user, String platform, String externalId, String canonicalUrl) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO jobs (id, user_id, source_platform, external_id, canonical_url,
                    company, title, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 'Synthetic company', 'Synthetic title', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, id, user, platform, externalId, canonicalUrl);
        return id;
    }

    private UUID insertResume(UUID user, String externalRef) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO resumes (id, user_id, label, external_ref, created_at, updated_at)
                VALUES (?, ?, 'Synthetic resume', ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, id, user, externalRef);
        return id;
    }

    private UUID insertVersion(UUID user, UUID resume, int number) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO resume_versions (id, user_id, resume_id, version_number, created_at)
                VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)
                """, id, user, resume, number);
        return id;
    }

    private UUID insertApplication(UUID user, UUID job, UUID resume, UUID version, boolean confirmed, boolean simulated) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO applications (id, user_id, job_id, used_resume_id, used_resume_version_id,
                    confirmed_by_user, simulated, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, id, user, job, resume, version, confirmed, simulated);
        return id;
    }

    private void expectSqlState(String state, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(DataIntegrityViolationException.class,
                failure -> assertThat(failure.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class,
                        sql -> assertThat(sql.getSQLState()).isEqualTo(state)));
    }

    private static String sizedText(int bytes, boolean multibyte) {
        String value = multibyte ? "\u00e9".repeat(bytes / 2) + "a".repeat(bytes % 2) : "a".repeat(bytes);
        assertThat(value.getBytes(StandardCharsets.UTF_8)).hasSize(bytes);
        return value;
    }
}
