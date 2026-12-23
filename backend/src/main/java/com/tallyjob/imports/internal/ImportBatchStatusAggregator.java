package com.tallyjob.imports.internal;

import java.util.List;

/** Pure aggregation of final {@link ImportBatchStatus} from item statuses. */
public final class ImportBatchStatusAggregator {
    private ImportBatchStatusAggregator() {}

    public static ImportBatchStatus aggregate(List<ImportItemStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return ImportBatchStatus.REVIEW;
        }
        int success = 0;
        int problem = 0;
        int invalid = 0;
        int pending = 0;
        for (ImportItemStatus status : statuses) {
            switch (status) {
                case IMPORTED, DUPLICATE, SIMULATED -> success++;
                case INVALID -> {
                    problem++;
                    invalid++;
                }
                case REVIEW, FAILED -> problem++;
                case PENDING -> pending++;
            }
        }
        if (problem == 0 && pending == 0 && success == statuses.size()) {
            return ImportBatchStatus.COMPLETED;
        }
        if (success > 0 && (problem > 0 || pending > 0)) {
            return ImportBatchStatus.PARTIAL;
        }
        if (success == 0 && invalid == statuses.size()) {
            return ImportBatchStatus.INVALID;
        }
        if (success == 0 && problem > 0) {
            return ImportBatchStatus.REVIEW;
        }
        return ImportBatchStatus.RECEIVED;
    }
}
