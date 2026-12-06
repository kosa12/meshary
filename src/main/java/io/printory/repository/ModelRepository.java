package io.printory.repository;

import io.printory.exception.ModelNotFoundException;
import io.printory.model.Ids;
import io.printory.model.LibraryModel;
import io.printory.model.ModelMetadata;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.Record9;
import org.jooq.Records;
import org.jooq.SelectConditionStep;
import org.springframework.stereotype.Repository;

import static io.printory.database.generated.Tables.MODELS;
import static io.printory.database.generated.Tables.REVISIONS;
import static org.jooq.impl.DSL.greatest;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.val;

@Repository
@RequiredArgsConstructor
public class ModelRepository {

    static final String DRAFT = "DRAFT";
    private final DSLContext database;

    public List<LibraryModel> list(UUID owner, long offset, int limit) {
        return byOwner(database, owner).orderBy(MODELS.UPDATED_AT.desc(), MODELS.ID)
                .limit(limit).offset(offset).fetch(Records.mapping(ModelRepository::view));
    }

    /** Ids of the owner's models matching a prepared FTS5 query, best match first. */
    public List<UUID> search(UUID owner, String match, long offset, int limit) {
        return database.resultQuery("""
                SELECT m.id FROM model_search
                JOIN model_search_docs d ON d.doc_id = model_search.rowid
                JOIN models m ON m.id = d.model_id
                WHERE model_search MATCH ? AND m.owner_id = ?
                ORDER BY bm25(model_search, 10.0, 2.0, 5.0, 1.0), m.updated_at DESC, m.id
                LIMIT ? OFFSET ?""", match, owner.toString(), limit, offset)
                .fetch(row -> UUID.fromString(row.get(0, String.class)));
    }

    public List<LibraryModel> findAll(UUID owner, List<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return byOwner(database, owner).and(MODELS.ID.in(ids.stream().map(UUID::toString).toList()))
                .fetch(Records.mapping(ModelRepository::view));
    }

    public Optional<LibraryModel> find(UUID owner, UUID id) {
        return find(database, owner, id);
    }

    public boolean exists(UUID owner, UUID id) {
        return database.fetchExists(selectOne().from(MODELS)
                .where(MODELS.OWNER_ID.eq(owner.toString()).and(MODELS.ID.eq(id.toString()))));
    }

    public LibraryModel create(UUID owner, ModelMetadata metadata) {
        var id = Ids.next();
        var now = System.currentTimeMillis();

        return database.transactionResult(configuration -> {
            var sql = configuration.dsl();
            sql.insertInto(MODELS, MODELS.ID, MODELS.OWNER_ID, MODELS.TITLE, MODELS.DESCRIPTION, MODELS.AUTHOR,
                            MODELS.SOURCE_URL, MODELS.LICENSE, MODELS.CREATED_AT, MODELS.UPDATED_AT)
                    .values(id.toString(), owner.toString(), metadata.title(), metadata.description(), metadata.author(),
                            metadata.sourceUrl(), metadata.license(), now, now).execute();
            sql.insertInto(REVISIONS, REVISIONS.ID, REVISIONS.MODEL_ID, REVISIONS.STATE, REVISIONS.CREATED_AT)
                    .values(Ids.next().toString(), id.toString(), DRAFT, now).execute();
            return find(sql, owner, id).orElseThrow(ModelNotFoundException::new);
        });
    }

    public Optional<LibraryModel> update(UUID owner, UUID id, ModelMetadata metadata) {
        return database.transactionResult(configuration -> {
            var sql = configuration.dsl();
            var changed = sql.update(MODELS).set(MODELS.TITLE, metadata.title())
                    .set(MODELS.DESCRIPTION, metadata.description()).set(MODELS.AUTHOR, metadata.author())
                    .set(MODELS.SOURCE_URL, metadata.sourceUrl()).set(MODELS.LICENSE, metadata.license())
                    .set(MODELS.UPDATED_AT, greatest(MODELS.UPDATED_AT, val(System.currentTimeMillis())))
                    .where(MODELS.OWNER_ID.eq(owner.toString()).and(MODELS.ID.eq(id.toString()))).execute();
            if (changed == 0) {
                return Optional.empty();
            }
            return Optional.of(find(sql, owner, id).orElseThrow(ModelNotFoundException::new));
        });
    }

    public boolean delete(UUID owner, UUID id) {
        return database.deleteFrom(MODELS).where(MODELS.OWNER_ID.eq(owner.toString()).and(MODELS.ID.eq(id.toString())))
                .execute() == 1;
    }

    private static Optional<LibraryModel> find(DSLContext sql, UUID owner, UUID id) {
        return byOwner(sql, owner).and(MODELS.ID.eq(id.toString())).fetchOptional(Records.mapping(ModelRepository::view));
    }

    private static SelectConditionStep<Record9<String, String, String, String, String, String, Long, Long, String>>
            byOwner(DSLContext sql, UUID owner) {
        return sql.select(MODELS.ID, MODELS.TITLE, MODELS.DESCRIPTION, MODELS.AUTHOR, MODELS.SOURCE_URL, MODELS.LICENSE,
                        MODELS.CREATED_AT, MODELS.UPDATED_AT, REVISIONS.ID)
                .from(MODELS).leftJoin(REVISIONS).on(REVISIONS.MODEL_ID.eq(MODELS.ID).and(REVISIONS.STATE.eq(DRAFT)))
                .where(MODELS.OWNER_ID.eq(owner.toString()));
    }

    private static LibraryModel view(String id, String title, String description, String author, String sourceUrl,
            String license, long createdAt, long updatedAt, String draftId) {
        return new LibraryModel(UUID.fromString(id), title, description, author, sourceUrl, license, createdAt, updatedAt,
                draftId == null ? null : UUID.fromString(draftId), null, List.of(), List.of());
    }
}
