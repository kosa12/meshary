package io.meshary.repository;

import io.meshary.exception.BlobNotFoundException;
import io.meshary.exception.DraftNotFoundException;
import io.meshary.exception.DraftFileNotFoundException;
import io.meshary.exception.PathTakenException;
import io.meshary.exception.QuotaExceededException;
import io.meshary.model.StoredBlob;
import io.meshary.model.DraftFile;
import io.meshary.model.UploadPath;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Record7;
import org.jooq.Records;
import org.jooq.SelectConditionStep;
import org.springframework.stereotype.Repository;

import static io.meshary.database.generated.Tables.ACCOUNTS;
import static io.meshary.database.generated.Tables.BLOBS;
import static io.meshary.database.generated.Tables.MODELS;
import static io.meshary.database.generated.Tables.REVISIONS;
import static io.meshary.database.generated.Tables.REVISION_FILES;
import static org.jooq.impl.DSL.greatest;
import static org.jooq.impl.DSL.lower;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.val;

@Repository
@RequiredArgsConstructor
public class DraftFileRepository {

    private final DSLContext database;

    public List<Entry> list(UUID owner, UUID model, UUID draft) {
        return files(database, owner, model, draft).orderBy(REVISION_FILES.CREATED_AT, REVISION_FILES.ID)
                .fetch(Records.mapping(DraftFileRepository::entry));
    }

    public Optional<Entry> find(UUID owner, UUID model, UUID draft, UUID id) {
        return find(database, owner, model, draft, id);
    }

    public boolean publishedExists(UUID owner, UUID model, UUID revision) {
        return database.fetchExists(selectOne().from(REVISIONS).join(MODELS).on(REVISIONS.MODEL_ID.eq(MODELS.ID))
                .where(within(owner, model, revision, RevisionRepository.PUBLISHED)));
    }

    public List<Entry> listPublished(UUID owner, UUID model, UUID revision) {
        return files(database, within(owner, model, revision, RevisionRepository.PUBLISHED), owner)
                .orderBy(REVISION_FILES.CREATED_AT, REVISION_FILES.ID).fetch(Records.mapping(DraftFileRepository::entry));
    }

    public Optional<Entry> findPublished(UUID owner, UUID model, UUID revision, UUID id) {
        return files(database, within(owner, model, revision, RevisionRepository.PUBLISHED), owner)
                .and(REVISION_FILES.ID.eq(id.toString())).fetchOptional(Records.mapping(DraftFileRepository::entry));
    }

    public boolean draftExists(UUID owner, UUID model, UUID draft) {
        return draftExists(database, owner, model, draft);
    }

    public DraftFile attachReadyBlob(UUID owner, UUID model, UUID draft, UUID id, UploadPath path, StoredBlob blob, UUID replaces) {
        var now = System.currentTimeMillis();

        return database.transactionResult(configuration -> {
            var sql = configuration.dsl();
            if (replaces != null) {
                // A fresh file ID makes stale replacements fail and keeps cached previews distinct.
                var retry = find(sql, owner, model, draft, id);
                if (retry.isPresent()) return retry.get().file();
                var old = find(sql, owner, model, draft, replaces).orElseThrow(DraftFileNotFoundException::new);
                if (!old.file().path().equals(path.path())) throw new PathTakenException();
                sql.deleteFrom(REVISION_FILES).where(REVISION_FILES.REVISION_ID.eq(draft.toString())
                        .and(REVISION_FILES.OWNER_ID.eq(owner.toString())).and(REVISION_FILES.ID.eq(replaces.toString()))).execute();
            }
            // BEGIN IMMEDIATE serializes the quota decision with the reference and its usage triggers.
            var blobId = blob.id();
            var usage = sql.select(ACCOUNTS.USED_BYTES, ACCOUNTS.QUOTA_BYTES).from(ACCOUNTS)
                    .where(ACCOUNTS.ID.eq(owner.toString())).fetchSingle();
            var quota = usage.value2();
            if (quota != null && blob.sizeBytes() > quota - usage.value1()
                    && !sql.fetchExists(selectOne().from(REVISION_FILES).where(REVISION_FILES.OWNER_ID.eq(owner.toString())
                            .and(REVISION_FILES.BLOB_ID.eq(blobId.toString()))))) {
                throw new QuotaExceededException(usage.value1(), quota);
            }
            // Paths are unique within a draft, ignoring case so exports also work on case-insensitive systems.
            if (sql.fetchExists(selectOne().from(REVISION_FILES).join(REVISIONS).on(REVISION_FILES.REVISION_ID.eq(REVISIONS.ID))
                    .join(MODELS).on(REVISION_FILES.MODEL_ID.eq(MODELS.ID))
                    .where(editable(owner, model, draft).and(REVISION_FILES.ID.ne(id.toString()))
                            .and(lower(REVISION_FILES.RELATIVE_PATH).eq(path.path().toLowerCase(Locale.ROOT)))))) {
                throw new PathTakenException();
            }
            var inserted = sql.insertInto(REVISION_FILES, REVISION_FILES.REVISION_ID, REVISION_FILES.ID,
                            REVISION_FILES.MODEL_ID, REVISION_FILES.OWNER_ID, REVISION_FILES.BLOB_ID,
                            REVISION_FILES.RELATIVE_PATH, REVISION_FILES.KIND, REVISION_FILES.CREATED_AT)
                    .select(sql.select(REVISIONS.ID, val(id.toString()), MODELS.ID, MODELS.OWNER_ID, BLOBS.ID,
                                    val(path.path()), val(path.kind()), val(now))
                            .from(REVISIONS).join(MODELS).on(REVISIONS.MODEL_ID.eq(MODELS.ID))
                            .join(BLOBS).on(BLOBS.OWNER_ID.eq(MODELS.OWNER_ID).and(BLOBS.ID.eq(blobId.toString())))
                            .where(editable(owner, model, draft).and(BLOBS.STATE.eq(BlobRepository.READY))))
                    .onConflict(REVISION_FILES.REVISION_ID, REVISION_FILES.ID).doNothing().execute();
            if (inserted > 0) {
                sql.update(MODELS).set(MODELS.UPDATED_AT, greatest(MODELS.UPDATED_AT, val(now)))
                        .where(MODELS.ID.eq(model.toString()).and(MODELS.OWNER_ID.eq(owner.toString()))).execute();
            }
            return find(sql, owner, model, draft, id).map(Entry::file).orElseThrow(() -> {
                if (!draftExists(sql, owner, model, draft)) {
                    throw new DraftNotFoundException();
                }
                return new BlobNotFoundException();
            });
        });
    }

    /** Removes the file's reference from the draft; its stored bytes stay available for other references. */
    public boolean remove(UUID owner, UUID model, UUID draft, UUID id) {
        return database.transactionResult(configuration -> {
            var sql = configuration.dsl();
            if (!draftExists(sql, owner, model, draft)) {
                return false;
            }
            var removed = sql.deleteFrom(REVISION_FILES).where(REVISION_FILES.REVISION_ID.eq(draft.toString())
                    .and(REVISION_FILES.ID.eq(id.toString())).and(REVISION_FILES.OWNER_ID.eq(owner.toString()))).execute();
            if (removed > 0) {
                sql.update(MODELS).set(MODELS.UPDATED_AT, greatest(MODELS.UPDATED_AT, val(System.currentTimeMillis())))
                        .where(MODELS.ID.eq(model.toString()).and(MODELS.OWNER_ID.eq(owner.toString()))).execute();
            }
            return removed > 0;
        });
    }

    private static Condition editable(UUID owner, UUID model, UUID draft) {
        return within(owner, model, draft, ModelRepository.DRAFT);
    }

    private static Condition within(UUID owner, UUID model, UUID revision, String state) {
        return MODELS.OWNER_ID.eq(owner.toString()).and(MODELS.ID.eq(model.toString()))
                .and(REVISIONS.ID.eq(revision.toString())).and(REVISIONS.STATE.eq(state));
    }

    private static boolean draftExists(DSLContext sql, UUID owner, UUID model, UUID draft) {
        return sql.fetchExists(selectOne().from(REVISIONS).join(MODELS).on(REVISIONS.MODEL_ID.eq(MODELS.ID))
                .where(editable(owner, model, draft)));
    }

    private static SelectConditionStep<Record7<String, String, String, Long, Long, String, String>>
            files(DSLContext sql, UUID owner, UUID model, UUID draft) {
        return files(sql, within(owner, model, draft, ModelRepository.DRAFT), owner);
    }

    private static SelectConditionStep<Record7<String, String, String, Long, Long, String, String>>
            files(DSLContext sql, Condition scope, UUID owner) {

        return sql.select(REVISION_FILES.ID, REVISION_FILES.RELATIVE_PATH, REVISION_FILES.KIND, BLOBS.SIZE_BYTES,
                        REVISION_FILES.CREATED_AT, BLOBS.ID, BLOBS.SHA256)
                .from(REVISION_FILES).join(REVISIONS).on(REVISION_FILES.REVISION_ID.eq(REVISIONS.ID))
                .join(MODELS).on(REVISION_FILES.MODEL_ID.eq(MODELS.ID))
                .join(BLOBS).on(REVISION_FILES.BLOB_ID.eq(BLOBS.ID).and(REVISION_FILES.OWNER_ID.eq(BLOBS.OWNER_ID)))
                .where(scope.and(REVISION_FILES.OWNER_ID.eq(owner.toString())));
    }

    private static Optional<Entry> find(DSLContext sql, UUID owner, UUID model, UUID draft, UUID id) {
        return files(sql, owner, model, draft).and(REVISION_FILES.ID.eq(id.toString()))
                .fetchOptional(Records.mapping(DraftFileRepository::entry));
    }

    private static Entry entry(String id, String path, String kind, long size, long createdAt, String blobId, String sha256) {
        var format = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        return new Entry(new DraftFile(UUID.fromString(id), path, kind, size, createdAt, format, sha256, null), UUID.fromString(blobId));
    }

    public record Entry(DraftFile file, UUID blobId) {}
}
