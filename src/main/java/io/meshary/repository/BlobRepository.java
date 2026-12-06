package io.meshary.repository;

import io.meshary.model.StoredBlob;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record6;
import org.jooq.Records;
import org.jooq.SelectConditionStep;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;

import static io.meshary.database.generated.Tables.BLOBS;
import static io.meshary.database.generated.Tables.REVISION_FILES;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.notExists;
import static org.jooq.impl.DSL.selectOne;

@Repository
@RequiredArgsConstructor
public class BlobRepository {

    public static final String RECEIVING = "RECEIVING";
    public static final String STAGING = "STAGING";
    public static final String READY = "READY";
    public static final String MISSING = "MISSING";
    public static final String BLOCKED = "BLOCKED";

    private final DSLContext database;

    public List<BlobRow> scanAfter(String cursor, int limit) {
        return rows().and(BLOBS.ID.gt(cursor)).orderBy(BLOBS.ID).limit(limit).fetch(Records.mapping(BlobRow::new));
    }

    public void beginReceipt(String owner, String ticket) {
        database.insertInto(BLOBS, BLOBS.ID, BLOBS.OWNER_ID, BLOBS.STATE, BLOBS.STAGING_ID, BLOBS.TOUCHED_AT)
                .values(ticket, owner, RECEIVING, ticket, System.currentTimeMillis()).execute();
    }

    public boolean hasReceivingTicket(String ticket) {
        return database.fetchExists(selectOne().from(BLOBS).where(BLOBS.ID.eq(ticket).and(BLOBS.STATE.eq(RECEIVING))));
    }

    public void deleteReceipt(String ticket) {
        deleteReceipt(database, ticket);
    }

    public void reserve(BlobRow row) {
        database.transaction(configuration -> {
            var sql = configuration.dsl();
            if (!row.id().equals(row.stagingId())) {
                deleteReceipt(sql, row.stagingId());
            }
            sql.update(BLOBS).set(BLOBS.SHA256, row.sha256()).set(BLOBS.SIZE_BYTES, row.size())
                    .set(BLOBS.STATE, STAGING).set(BLOBS.STAGING_ID, row.stagingId()).where(BLOBS.ID.eq(row.id()))
                    .execute();
        });
    }

    public Optional<BlobRow> findReady(String owner, String id) {
        return rows().and(BLOBS.OWNER_ID.eq(owner)).and(BLOBS.ID.eq(id)).and(BLOBS.STATE.eq(READY))
                .fetchOptional(Records.mapping(BlobRow::new));
    }

    public @Nullable BlobRow findByHash(String owner, String hash) {
        return rows().and(BLOBS.OWNER_ID.eq(owner)).and(BLOBS.SHA256.eq(hash)).fetchOne(Records.mapping(BlobRow::new));
    }

    public void touch(String id) {
        database.update(BLOBS).set(BLOBS.TOUCHED_AT, System.currentTimeMillis()).where(BLOBS.ID.eq(id)).execute();
    }

    /** Stored files that no draft or revision refers to and that were last used before {@code cutoff}. */
    public List<BlobRow> findUnreferenced(long cutoff, int limit) {
        return rows().and(BLOBS.STATE.in(READY, MISSING)).and(BLOBS.TOUCHED_AT.lt(cutoff)).and(notExists(referencesTo(BLOBS.OWNER_ID, BLOBS.ID)))
                .orderBy(BLOBS.ID).limit(limit).fetch(Records.mapping(BlobRow::new));
    }

    public boolean isStillUnreferenced(String id, long cutoff) {
        return database.fetchExists(selectOne().from(BLOBS).where(BLOBS.ID.eq(id).and(BLOBS.STATE.in(READY, MISSING))
                .and(BLOBS.TOUCHED_AT.lt(cutoff)).and(notExists(referencesTo(BLOBS.OWNER_ID, BLOBS.ID)))));
    }

    /** Removes the row only if it is still unreferenced and untouched; the database also refuses to drop a referenced row. */
    public boolean deleteUnreferenced(String id, long cutoff) {
        return database.deleteFrom(BLOBS).where(BLOBS.ID.eq(id).and(BLOBS.STATE.in(READY, MISSING)).and(BLOBS.TOUCHED_AT.lt(cutoff))
                .and(notExists(referencesTo(BLOBS.OWNER_ID, BLOBS.ID)))).execute() == 1;
    }

    private static SelectConditionStep<?> referencesTo(Field<String> owner, Field<String> blob) {
        return selectOne().from(REVISION_FILES).where(REVISION_FILES.OWNER_ID.eq(owner).and(REVISION_FILES.BLOB_ID.eq(blob)));
    }

    public boolean hasUnavailableBlobs() {
        return database.fetchExists(selectOne().from(BLOBS).where(BLOBS.STATE.in(MISSING, BLOCKED)));
    }

    public void markReady(String id) {
        complete(id, READY);
    }

    public void markMissing(String id) {
        complete(id, MISSING);
    }

    public void markBlocked(String id) {
        database.update(BLOBS).set(BLOBS.STATE, BLOCKED).where(BLOBS.ID.eq(id)).execute();
    }

    private static void deleteReceipt(DSLContext sql, String ticket) {
        sql.deleteFrom(BLOBS).where(BLOBS.ID.eq(ticket).and(BLOBS.STATE.eq(RECEIVING))).execute();
    }

    private SelectConditionStep<Record6<String, String, String, Long, String, String>> rows() {
        return database.select(BLOBS.ID, BLOBS.OWNER_ID, BLOBS.SHA256, BLOBS.SIZE_BYTES, BLOBS.STAGING_ID, BLOBS.STATE)
                .from(BLOBS).where(noCondition());
    }

    private void complete(String id, String state) {
        database.update(BLOBS).set(BLOBS.STATE, state).setNull(BLOBS.STAGING_ID).where(BLOBS.ID.eq(id)).execute();
    }

    public record BlobRow(String id, String owner, String sha256, Long size, String stagingId, String state) {
        public StoredBlob summary() {
            return new StoredBlob(UUID.fromString(id), sha256, size);
        }
    }
}
