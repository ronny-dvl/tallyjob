package com.tallyjob.imports.internal;

import static com.tallyjob.imports.internal.ImportItemStatus.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ImportBatchStatusAggregatorTest {

    @Test
    void aggregatesBatchStatusAccordingToDomainRules() {
        assertThat(ImportBatchStatusAggregator.aggregate(List.of(IMPORTED, DUPLICATE, SIMULATED)))
                .isEqualTo(ImportBatchStatus.COMPLETED);
        assertThat(ImportBatchStatusAggregator.aggregate(List.of(IMPORTED, REVIEW)))
                .isEqualTo(ImportBatchStatus.PARTIAL);
        assertThat(ImportBatchStatusAggregator.aggregate(List.of(DUPLICATE, INVALID)))
                .isEqualTo(ImportBatchStatus.PARTIAL);
        assertThat(ImportBatchStatusAggregator.aggregate(List.of(SIMULATED, FAILED)))
                .isEqualTo(ImportBatchStatus.PARTIAL);
        assertThat(ImportBatchStatusAggregator.aggregate(List.of(REVIEW)))
                .isEqualTo(ImportBatchStatus.REVIEW);
        assertThat(ImportBatchStatusAggregator.aggregate(List.of(REVIEW, INVALID)))
                .isEqualTo(ImportBatchStatus.REVIEW);
        assertThat(ImportBatchStatusAggregator.aggregate(List.of(INVALID, INVALID)))
                .isEqualTo(ImportBatchStatus.INVALID);
        assertThat(ImportBatchStatusAggregator.aggregate(List.of()))
                .isEqualTo(ImportBatchStatus.REVIEW);
    }
}
