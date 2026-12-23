package com.tallyjob.application.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.tallyjob.application.ApplicationCatalog;
import com.tallyjob.shared.domain.Platform;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ApplicationFieldMergerTest {

    @Test
    void enrichesNullFieldsWithoutRegressingStatus() {
        UUID owner = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        Application existing = new Application(owner, jobId, true, false);
        existing.setStatus(ApplicationStatus.INTERVIEW);
        existing.setAssistedAiProvider(AiProvider.OPENAI);
        existing.setUsedResumeExternalRef("01");
        existing.setAppliedOn(LocalDate.of(2026, 1, 10));

        ApplicationCatalog.ApplicationImportData incoming = new ApplicationCatalog.ApplicationImportData(
                Platform.INDEED, null, null, "MUSE", "USER", "01",
                null, null, LocalDate.of(2026, 1, 10),
                "Confirmation receipt", 9000L, "BRL"
        );
        var outcome = ApplicationFieldMerger.mergeIntoExisting(existing, incoming, UUID.randomUUID(), Instant.now());

        assertThat(outcome.conflict()).isFalse();
        assertThat(existing.getStatus()).isEqualTo(ApplicationStatus.INTERVIEW);
        assertThat(existing.getApplicationActor()).isEqualTo(ApplicationActor.USER);
        assertThat(existing.getConfirmationEvidence()).isEqualTo("Confirmation receipt");
        assertThat(existing.getSalaryExpectation()).isEqualTo(9000L);
        assertThat(existing.getCurrency()).isEqualTo("BRL");
        assertThat(outcome.changes().path("fields").has("applicationActor")).isTrue();
    }

    @Test
    void detectsConflictsOnResumeActorAndAppliedDateWithoutMutating() {
        UUID owner = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();

        Application base = new Application(owner, jobId, true, false);
        base.setUsedResumeExternalRef("01");
        base.setApplicationActor(ApplicationActor.USER);
        base.setAppliedOn(LocalDate.of(2026, 1, 10));

        var resumeConflict = new ApplicationCatalog.ApplicationImportData(
                Platform.INDEED, null, null, "MUSE", "USER", "02",
                null, null, LocalDate.of(2026, 1, 10),
                "Ev", 5000L, "BRL"
        );
        assertThat(ApplicationFieldMerger.mergeIntoExisting(base, resumeConflict, UUID.randomUUID(), Instant.now()).conflict()).isTrue();
        assertThat(base.getSalaryExpectation()).isNull();

        var actorConflict = new ApplicationCatalog.ApplicationImportData(
                Platform.INDEED, null, null, "MUSE", "MUSE", "01",
                null, null, LocalDate.of(2026, 1, 10),
                "Ev", 5000L, "BRL"
        );
        assertThat(ApplicationFieldMerger.mergeIntoExisting(base, actorConflict, UUID.randomUUID(), Instant.now()).conflict()).isTrue();

        var dateConflict = new ApplicationCatalog.ApplicationImportData(
                Platform.INDEED, null, null, "MUSE", "USER", "01",
                null, null, LocalDate.of(2026, 1, 11),
                "Ev", 5000L, "BRL"
        );
        assertThat(ApplicationFieldMerger.mergeIntoExisting(base, dateConflict, UUID.randomUUID(), Instant.now()).conflict()).isTrue();
    }

    @Test
    void respectsUserProtectedFieldSources() {
        Application existing = new Application(UUID.randomUUID(), UUID.randomUUID(), true, false);
        Map<String, Object> sources = new LinkedHashMap<>();
        sources.put("confirmationEvidence", "USER");
        existing.setFieldSources(sources);

        var incoming = new ApplicationCatalog.ApplicationImportData(
                Platform.INDEED, null, null, "MUSE", "USER", "01",
                null, null, null, "Imported evidence", null, null
        );
        var outcome = ApplicationFieldMerger.mergeIntoExisting(existing, incoming, UUID.randomUUID(), Instant.now());

        assertThat(outcome.conflict()).isFalse();
        assertThat(existing.getConfirmationEvidence()).isNull();
        assertThat(existing.getApplicationActor()).isEqualTo(ApplicationActor.USER);
    }
}
