package com.tallyjob.opportunity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.tallyjob.opportunity.JobCatalog;
import com.tallyjob.shared.domain.Platform;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JobFieldMergerTest {

    @Test
    void enrichesEmptyFieldsWithoutOverwritingExistingValuesWithNullUnknownOrEmptyLists() {
        UUID owner = UUID.randomUUID();
        UUID item1 = UUID.randomUUID();
        UUID item2 = UUID.randomUUID();
        Instant now = Instant.parse("2026-01-10T12:00:00Z");

        Job job = new Job(owner);
        JobCatalog.JobImportData museData = new JobCatalog.JobImportData(
                Platform.INDEED, "ext-1", "https://example.invalid/job/1",
                "Synthetic Co", "Java Dev", null, "UNKNOWN", "UNKNOWN",
                "CLT", null, null, null, null, null,
                List.of(), List.of(), List.of(), List.of()
        );
        JobFieldMerger.merge(job, museData, "ext-1", "https://example.invalid/job/1", item1, now);

        // Enrich with richer ChatGPT data
        var salary = JsonNodeFactory.instance.objectNode().put("raw", "10000 BRL");
        JobCatalog.JobImportData chatData = new JobCatalog.JobImportData(
                Platform.INDEED, "ext-1", "https://example.invalid/job/1",
                "Other Co", "Other Title", "Remote - BR", "REMOTE", "MID_LEVEL",
                null, "Full-time", LocalDate.of(2026, 1, 5), "2 days ago", "Rich description", salary,
                List.of("Build APIs"), List.of("Java 21"), List.of("Spring Boot"), List.of("Health")
        );
        JobFieldMerger.merge(job, chatData, "ext-1", "https://example.invalid/job/1", item2, now);

        assertThat(job.getCompany()).isEqualTo("Synthetic Co");
        assertThat(job.getTitle()).isEqualTo("Java Dev");
        assertThat(job.getLocation()).isEqualTo("Remote - BR");
        assertThat(job.getWorkModel()).isEqualTo(WorkModel.REMOTE);
        assertThat(job.getSeniority()).isEqualTo(Seniority.MID_LEVEL);
        assertThat(job.getEmploymentType()).isEqualTo("CLT");
        assertThat(job.getWorkSchedule()).isEqualTo("Full-time");
        assertThat(job.getPostedOn()).isEqualTo(LocalDate.of(2026, 1, 5));
        assertThat(job.getPostedAtRelative()).isEqualTo("2 days ago");
        assertThat(job.getDescription()).isEqualTo("Rich description");
        assertThat(job.getSalary().path("raw").asText()).isEqualTo("10000 BRL");
        assertThat(job.getResponsibilities()).containsExactly("Build APIs");
        assertThat(job.getRequiredQualifications()).containsExactly("Java 21");
        assertThat(job.getPreferredQualifications()).containsExactly("Spring Boot");
        assertThat(job.getBenefits()).containsExactly("Health");
        assertThat(job.getFieldSources()).containsKey("company");
        assertThat(job.getFieldSources()).containsKey("responsibilities");

        // Merging empty/UNKNOWN data must never clear known fields
        JobCatalog.JobImportData sparse = new JobCatalog.JobImportData(
                Platform.UNKNOWN, null, null,
                null, null, null, "UNKNOWN", "UNKNOWN",
                null, null, null, null, null, null,
                List.of(), List.of(), List.of(), List.of()
        );
        boolean changed = JobFieldMerger.merge(job, sparse, null, null, UUID.randomUUID(), now);
        assertThat(changed).isFalse();
        assertThat(job.getWorkModel()).isEqualTo(WorkModel.REMOTE);
        assertThat(job.getResponsibilities()).containsExactly("Build APIs");
    }

    @Test
    void respectsUserMarkedFieldsInFieldSourcesIncludingDisposition() {
        Job job = new Job(UUID.randomUUID());
        Map<String, Object> sources = new LinkedHashMap<>();
        sources.put("location", "USER");
        sources.put("description", Map.of("source", "USER"));
        sources.put("disposition", Map.of("recordedBy", "USER"));
        job.setFieldSources(sources);

        JobCatalog.JobImportData incoming = new JobCatalog.JobImportData(
                Platform.INDEED, "ext-2", "https://example.invalid/job/2",
                "Co", "Title", "Sao Paulo", "HYBRID", "SENIOR",
                null, null, null, null, "Imported description", null,
                List.of(), List.of(), List.of(), List.of()
        );
        JobFieldMerger.merge(job, incoming, "ext-2", "https://example.invalid/job/2", UUID.randomUUID(), Instant.now());
        boolean skipped = JobFieldMerger.applySkippedDisposition(job, UUID.randomUUID(), Instant.now());

        assertThat(job.getLocation()).isNull();
        assertThat(job.getDescription()).isNull();
        assertThat(skipped).isFalse();
        assertThat(job.getDisposition()).isNull();
        assertThat(job.getCompany()).isEqualTo("Co");
    }
}
