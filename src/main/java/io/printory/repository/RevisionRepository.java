package io.printory.repository;

import io.printory.exception.DraftExistsException;
import io.printory.exception.DraftNotFoundException;
import io.printory.exception.EmptyRevisionException;
import io.printory.exception.ModelNotFoundException;
import io.printory.exception.RevisionNotFoundException;
import io.printory.model.Ids;
import io.printory.model.NewDraft;
import io.printory.model.PublishedRevision;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.exception.IntegrityConstraintViolationException;
import org.springframework.stereotype.Repository;

import static io.printory.database.generated.Tables.MODELS;
import static io.printory.database.generated.Tables.REVISIONS;
import static io.printory.database.generated.Tables.REVISION_FILES;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.exists;
import static org.jooq.impl.DSL.greatest;
import static org.jooq.impl.DSL.max;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.val;

@Repository
@RequiredArgsConstructor
public class RevisionRepository {

    static final String PUBLISHED = "PUBLISHED";
    private final DSLContext database;

    /**
     * Freezes the draft as the model's next revision and makes it current, in one transaction: a failure leaves the
     * draft and the previous current revision untouched.
     */
    public PublishedRevision publish(UUID owner, UUID model, UUID draft, String changelog) {
        return database.transactionResult(configuration -> {
            var sql = configuration.dsl();
            var fileCount = sql.fetchCount(REVISION_FILES, REVISION_FILES.REVISION_ID.eq(draft.toString())
                    .and(REVISION_FILES.MODEL_ID.eq(model.toString())).and(REVISION_FILES.OWNER_ID.eq(owner.toString())));
            var now = System.currentTimeMillis();
            var sequence = sql.select(coalesce(max(REVISIONS.SEQUENCE), 0).plus(1)).from(REVISIONS)
                    .where(REVISIONS.MODEL_ID.eq(model.toString())).fetchOne(0, Integer.class);
            var changed = sql.update(REVISIONS).set(REVISIONS.STATE, PUBLISHED).set(REVISIONS.SEQUENCE, sequence)
                    .set(REVISIONS.CHANGELOG, changelog).set(REVISIONS.PUBLISHED_AT, now)
                    .where(REVISIONS.ID.eq(draft.toString()).and(REVISIONS.MODEL_ID.eq(model.toString()))
                            .and(REVISIONS.STATE.eq(ModelRepository.DRAFT))
                            .and(exists(selectOne().from(MODELS).where(MODELS.ID.eq(model.toString())
                                    .and(MODELS.OWNER_ID.eq(owner.toString()))))))
                    .execute();
            if (changed == 0) {
                throw new DraftNotFoundException();
            }
            if (fileCount == 0) {
                // Rolls the update back: the draft stays a draft.
                throw new EmptyRevisionException();
            }
            sql.update(MODELS).set(MODELS.CURRENT_REVISION_ID, draft.toString())
                    .set(MODELS.UPDATED_AT, greatest(MODELS.UPDATED_AT, val(now)))
                    .where(MODELS.ID.eq(model.toString()).and(MODELS.OWNER_ID.eq(owner.toString()))).execute();
            return new PublishedRevision(draft, sequence, changelog, now, fileCount);
        });
    }

    /**
     * Starts the model's draft as a copy of a published revision's file references (no bytes are copied).
     * {@code from} defaults to the current revision.
     */
    public NewDraft createDraft(UUID owner, UUID model, UUID from) {
        try {
            return database.transactionResult(configuration -> {
                var sql = configuration.dsl();
                var current = sql.select(MODELS.CURRENT_REVISION_ID).from(MODELS)
                        .where(MODELS.ID.eq(model.toString()).and(MODELS.OWNER_ID.eq(owner.toString())))
                        .fetchOptional().orElseThrow(ModelNotFoundException::new).value1();
                if (sql.fetchExists(selectOne().from(REVISIONS).where(REVISIONS.MODEL_ID.eq(model.toString())
                        .and(REVISIONS.STATE.eq(ModelRepository.DRAFT))))) {
                    throw new DraftExistsException();
                }
                var base = from != null ? from.toString() : current;
                if (base == null || !sql.fetchExists(selectOne().from(REVISIONS).where(REVISIONS.ID.eq(base)
                        .and(REVISIONS.MODEL_ID.eq(model.toString())).and(REVISIONS.STATE.eq(PUBLISHED))))) {
                    throw new RevisionNotFoundException();
                }
                var now = System.currentTimeMillis();
                var draft = Ids.next();
                sql.insertInto(REVISIONS, REVISIONS.ID, REVISIONS.MODEL_ID, REVISIONS.STATE, REVISIONS.CREATED_AT,
                        REVISIONS.BASE_REVISION_ID).values(draft.toString(), model.toString(), ModelRepository.DRAFT, now, base)
                        .execute();
                var copied = sql.insertInto(REVISION_FILES, REVISION_FILES.REVISION_ID, REVISION_FILES.ID,
                                REVISION_FILES.MODEL_ID, REVISION_FILES.OWNER_ID, REVISION_FILES.BLOB_ID,
                                REVISION_FILES.RELATIVE_PATH, REVISION_FILES.KIND, REVISION_FILES.CREATED_AT)
                        .select(sql.select(val(draft.toString()), REVISION_FILES.ID, REVISION_FILES.MODEL_ID,
                                        REVISION_FILES.OWNER_ID, REVISION_FILES.BLOB_ID, REVISION_FILES.RELATIVE_PATH,
                                        REVISION_FILES.KIND, REVISION_FILES.CREATED_AT)
                                .from(REVISION_FILES).where(REVISION_FILES.REVISION_ID.eq(base)
                                        .and(REVISION_FILES.OWNER_ID.eq(owner.toString()))))
                        .execute();
                sql.update(MODELS).set(MODELS.UPDATED_AT, greatest(MODELS.UPDATED_AT, val(now)))
                        .where(MODELS.ID.eq(model.toString())).execute();
                return new NewDraft(draft, UUID.fromString(base), copied);
            });
        } catch (IntegrityConstraintViolationException concurrent) {
            // The one-draft-per-model index rejected a simultaneous request.
            throw new DraftExistsException();
        }
    }
}
