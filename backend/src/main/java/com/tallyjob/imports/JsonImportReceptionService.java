package com.tallyjob.imports;

import com.tallyjob.identity.UserDirectory;
import com.tallyjob.imports.internal.*;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Module entry point for trusted internal callers. No authentication, endpoints or domain effects. */
@Service
public class JsonImportReceptionService {
    public record Receipt(UUID batchId, String contractType, String status, boolean repeatedFile, int itemCount) {}
    private final UserDirectory users;
    private final ImportBatchRepository batches;
    private final ImportItemRepository items;
    private final JsonImportInspector inspector;
    private final RawImportStorage storage;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public JsonImportReceptionService(UserDirectory users, ImportBatchRepository batches, ImportItemRepository items,
            JsonImportInspector inspector, RawImportStorage storage, JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.users = users;
        this.batches = batches;
        this.items = items;
        this.inspector = inspector;
        this.storage = storage;
        this.jdbc = jdbc;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Caller retains ownership of the stream. Oversize input is rejected without accepting a partial file. */
    public Receipt receive(UUID userId, String sourceFilename, InputStream input) throws IOException {
        Objects.requireNonNull(userId, "userId");
        byte[] bytes = Objects.requireNonNull(input, "input").readNBytes(ImportJson.MAX_BYTES + 1);
        if (bytes.length > ImportJson.MAX_BYTES) throw new IllegalArgumentException("File exceeds 5 MiB; no partial file accepted");
        String fileHash = ImportJson.hash(bytes);
        var inspected = inspector.inspect(bytes);
        return transaction.execute(tx -> persist(userId, sourceFilename, bytes, fileHash, inspected));
    }

    private Receipt persist(UUID user, String filename, byte[] bytes, String hash, JsonImportInspector.Inspection data) {
        users.requireExistingUser(user);
        // A transaction-scoped cross-process lock serializes receipts for this owner, including external ID conflicts.
        // Hash collisions here only serialize unrelated owners; ownership still uses full UUIDs and database constraints.
        long lockKey = user.getMostSignificantBits() ^ user.getLeastSignificantBits();
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            try (var statement = connection.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                statement.setLong(1, lockKey);
                statement.execute();
            }
            return null;
        });
        var existing = batches.findByUserIdAndFileSha256(user, hash);
        if (existing.isPresent()) {
            ImportBatch batch = existing.get();
            return receipt(batch, true, Math.toIntExact(items.countByUserIdAndBatchId(user, batch.getId())));
        }
        String storageKey;
        try { storageKey = storage.save(user, hash, bytes); }
        catch (IOException failure) { throw new UncheckedIOException("Cannot preserve original file", failure); }
        boolean conflict = data.externalId() != null && !batches
                .findAllByUserIdAndContractTypeAndExternalBatchId(user, data.type(), data.externalId()).isEmpty();
        ImportBatch batch = new ImportBatch(user, data.type(), data.version(), data.externalId(), hash,
                filename, data.exportedAt(), data.envelope(), storageKey);
        batch.setEnvelopeValid(data.envelopeValid());
        batch.setStatus(conflict ? ImportBatchStatus.REVIEW : data.status());
        batch.setValidationErrors(data.errors().deepCopy());
        if (conflict) ((com.fasterxml.jackson.databind.node.ArrayNode) batch.getValidationErrors())
                .addObject().put("code", "BATCH_ID_CONFLICT").put("path", "$.batchId");
        batch = batches.save(batch);
        List<ImportItemStatus> states = new ArrayList<>();
        for (var source : data.items()) {
            ImportItem item = new ImportItem(user, batch.getId(), source.number(), source.payload(),
                    source.effectKey(), source.simulated(), source.declaredStatus());
            item.setStatus(source.status());
            item.setValidationErrors(source.errors().deepCopy());
            item.setReviewReasons(source.reviewReasons().deepCopy());
            if (item.getStatus() == ImportItemStatus.PENDING) {
                var applied = items.findFirstByUserIdAndEffectKeyAndStatusOrderByCreatedAtAscIdAsc(user, source.effectKey(), ImportItemStatus.IMPORTED);
                if (applied.isPresent()) {
                    item.setStatus(ImportItemStatus.DUPLICATE);
                    item.setDuplicateOfItemId(applied.get().getId());
                } else if (items.findFirstByUserIdAndEffectKeyOrderByCreatedAtAscIdAsc(user, source.effectKey()).isPresent()) {
                    review(item, "REPEATED_RECORD");
                }
            }
            if (conflict && item.getStatus() == ImportItemStatus.PENDING) review(item, "BATCH_ID_CONFLICT");
            items.save(item);
            states.add(item.getStatus());
        }
        if (!conflict && !states.isEmpty()) batch.setStatus(JsonImportInspector.state(states));
        return receipt(batch, false, states.size());
    }

    private void review(ImportItem item, String code) {
        item.setStatus(ImportItemStatus.REVIEW);
        ((com.fasterxml.jackson.databind.node.ArrayNode) item.getReviewReasons()).addObject().put("code", code).put("path", "$");
    }

    private Receipt receipt(ImportBatch batch, boolean repeated, int count) {
        return new Receipt(batch.getId(), batch.getContractType().name(), batch.getStatus().name(), repeated, count);
    }
}
