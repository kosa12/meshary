package io.meshary.repository;

import io.meshary.exception.ModelNotFoundException;
import io.meshary.model.Ids;
import io.meshary.model.LibraryModel;
import io.meshary.model.ModelFilter;
import io.meshary.model.ModelMetadata;

import java.util.*;

import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.exception.IntegrityConstraintViolationException;
import org.jooq.Record11;
import org.jooq.Records;
import org.jooq.SelectConditionStep;
import org.springframework.stereotype.Repository;

import static io.meshary.database.generated.Tables.MODELS;
import static io.meshary.database.generated.Tables.MODEL_FAVORITES;
import static io.meshary.database.generated.Tables.REVISIONS;
import static org.jooq.impl.DSL.greatest;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.val;

@Repository
@RequiredArgsConstructor
public class ModelRepository {

    static final String DRAFT = "DRAFT";
    private final DSLContext database;

    /** Ids of the owner's models that pass the filter, in the requested order. */
    public List<UUID> ids(UUID owner, ModelFilter filter, long offset, int limit) {
        if (filter.sort() == ModelFilter.Sort.RELEVANCE && !filter.favorite() && filter.collection() == null
                && filter.tag() == null && filter.extensions() == null) {
            return database.resultQuery("""
                    SELECT d.model_id FROM model_search JOIN model_search_docs d ON d.doc_id = model_search.rowid
                    WHERE d.owner_id = ? AND model_search MATCH ?
                    ORDER BY bm25(model_search, 10.0, 2.0, 5.0, 1.0), d.updated_at DESC, d.model_id LIMIT ? OFFSET ?
                    """, owner.toString(), filter.match(), limit, offset)
                    .fetch(row -> UUID.fromString(row.get(0, String.class)));
        }
        // Sorting a small set beats probing every model. For dense favorites keep the ordered model index.
        boolean favoritesFirst = filter.favorite() && filter.match() == null && database.selectOne().from(MODEL_FAVORITES)
                .where(MODEL_FAVORITES.OWNER_ID.eq(owner.toString())).limit(1).offset(256).fetchOne() == null;
        var sql = new StringBuilder(favoritesFirst
                ? "SELECT m.id FROM model_favorites f CROSS JOIN models m ON m.id = f.model_id AND m.owner_id = f.owner_id"
                : "SELECT m.id FROM models m");
        var args = new ArrayList<>();
        if (filter.match() != null) {
            sql.append(" JOIN model_search_docs d ON d.model_id = m.id JOIN model_search ON model_search.rowid = d.doc_id");
        }
        sql.append(favoritesFirst ? " WHERE f.owner_id = ?" : " WHERE m.owner_id = ?");
        args.add(owner.toString());
        if (filter.match() != null) {
            sql.append(" AND model_search MATCH ?");
            args.add(filter.match());
        }
        var labels = new java.util.LinkedHashMap<UUID, String>();
        if (filter.collection() != null) {
            labels.put(filter.collection(), "COLLECTION");
        }
        if (filter.tag() != null) {
            labels.put(filter.tag(), "TAG");
        }
        labels.forEach((label, kind) -> {
            sql.append(" AND EXISTS (SELECT 1 FROM model_labels ml JOIN labels l ON l.id = ml.label_id AND l.owner_id = ml.owner_id"
                    + " WHERE ml.model_id = m.id AND ml.owner_id = m.owner_id AND ml.label_id = ? AND l.kind = ?)");
            args.add(label.toString());
            args.add(kind);
        });
        if (filter.favorite() && !favoritesFirst) {
            sql.append(" AND EXISTS (SELECT 1 FROM model_favorites f WHERE f.model_id = m.id AND f.owner_id = m.owner_id)");
        }
        if (filter.extensions() != null) {
            sql.append(" AND EXISTS (SELECT 1 FROM revision_files rf WHERE rf.model_id = m.id AND rf.revision_id ="
                    + " coalesce(m.current_revision_id, (SELECT r.id FROM revisions r WHERE r.model_id = m.id AND r.state = 'DRAFT'))"
                    + " AND (");
            for (int index = 0; index < filter.extensions().size(); index++) {
                sql.append(index == 0 ? "" : " OR ").append("lower(rf.relative_path) LIKE ?");
                args.add("%." + filter.extensions().get(index));
            }
            sql.append("))");
        }
        sql.append(switch (filter.sort()) {
            case UPDATED -> " ORDER BY m.updated_at DESC, m.id";
            case CREATED -> " ORDER BY m.created_at DESC, m.id";
            case TITLE -> " ORDER BY m.title COLLATE NOCASE, m.id";
            case RELEVANCE -> " ORDER BY bm25(model_search, 10.0, 2.0, 5.0, 1.0), m.updated_at DESC, m.id";
        }).append(" LIMIT ? OFFSET ?");
        args.add(limit);
        args.add(offset);
        return database.resultQuery(sql.toString(), args.toArray())
                .fetch(row -> UUID.fromString(row.get(0, String.class)));
    }

    public Set<UUID> favorites(UUID owner, List<UUID> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(database.select(MODEL_FAVORITES.MODEL_ID).from(MODEL_FAVORITES)
                .where(MODEL_FAVORITES.OWNER_ID.eq(owner.toString())
                        .and(MODEL_FAVORITES.MODEL_ID.in(ids.stream().map(UUID::toString).toList())))
                .fetch(row -> UUID.fromString(row.value1())));
    }

    public Set<UUID> setFavorites(UUID owner, List<UUID> ids, boolean favorite) {
        return database.transactionResult(configuration -> {
            var sql = configuration.dsl();
            var owned = sql.select(MODELS.ID).from(MODELS).where(MODELS.OWNER_ID.eq(owner.toString())
                    .and(MODELS.ID.in(ids.stream().map(UUID::toString).toList()))).fetchSet(MODELS.ID);
            if (owned.isEmpty()) {
                return Set.of();
            }
            if (favorite) {
                var insert = sql.insertInto(MODEL_FAVORITES, MODEL_FAVORITES.MODEL_ID, MODEL_FAVORITES.OWNER_ID,
                        MODEL_FAVORITES.CREATED_AT);
                long now = System.currentTimeMillis();
                owned.forEach(id -> insert.values(id, owner.toString(), now));
                insert.onConflictDoNothing().execute();
            } else {
                sql.deleteFrom(MODEL_FAVORITES).where(MODEL_FAVORITES.OWNER_ID.eq(owner.toString())
                        .and(MODEL_FAVORITES.MODEL_ID.in(owned))).execute();
            }
            return owned.stream().map(UUID::fromString).collect(java.util.stream.Collectors.toSet());
        });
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

    public record Created(LibraryModel model, boolean isNew) {}

    public LibraryModel create(UUID owner, ModelMetadata metadata) {
        return create(owner, metadata, null).model();
    }

    /** With an import key, repeating the call returns the model the key already created instead of a second one. */
    public Created create(UUID owner, ModelMetadata metadata, String importKey) {
        if (importKey != null) {
            var existing = findByImportKey(owner, importKey);
            if (existing.isPresent()) {
                return new Created(existing.get(), false);
            }
        }
        var id = Ids.next();
        var now = System.currentTimeMillis();

        try {
            return new Created(database.transactionResult(configuration -> {
                var sql = configuration.dsl();
                sql.insertInto(MODELS, MODELS.ID, MODELS.OWNER_ID, MODELS.TITLE, MODELS.DESCRIPTION, MODELS.AUTHOR,
                                MODELS.SOURCE_URL, MODELS.LICENSE, MODELS.IMPORT_KEY, MODELS.CREATED_AT, MODELS.UPDATED_AT)
                        .values(id.toString(), owner.toString(), metadata.title(), metadata.description(), metadata.author(),
                                metadata.sourceUrl(), metadata.license(), importKey, now, now).execute();
                sql.insertInto(REVISIONS, REVISIONS.ID, REVISIONS.MODEL_ID, REVISIONS.STATE, REVISIONS.CREATED_AT)
                        .values(Ids.next().toString(), id.toString(), DRAFT, now).execute();
                return find(sql, owner, id).orElseThrow(ModelNotFoundException::new);
            }), true);
        } catch (IntegrityConstraintViolationException failure) {
            if (importKey == null) {
                throw failure;
            }
            // A concurrent request with the same key won the race.
            return new Created(findByImportKey(owner, importKey).orElseThrow(() -> failure), false);
        }
    }

    private Optional<LibraryModel> findByImportKey(UUID owner, String importKey) {
        return database.select(MODELS.ID).from(MODELS)
                .where(MODELS.OWNER_ID.eq(owner.toString()).and(MODELS.IMPORT_KEY.eq(importKey)))
                .fetchOptional(row -> UUID.fromString(row.value1())).flatMap(id -> find(database, owner, id));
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

    private static SelectConditionStep<Record11<String, String, String, String, String, String, Long, Long, String, Integer, String>>
            byOwner(DSLContext sql, UUID owner) {
        var current = REVISIONS.as("current_revision");
        return sql.select(MODELS.ID, MODELS.TITLE, MODELS.DESCRIPTION, MODELS.AUTHOR, MODELS.SOURCE_URL, MODELS.LICENSE,
                        MODELS.CREATED_AT, MODELS.UPDATED_AT, REVISIONS.ID, current.SEQUENCE, REVISIONS.BASE_REVISION_ID)
                .from(MODELS).leftJoin(REVISIONS).on(REVISIONS.MODEL_ID.eq(MODELS.ID).and(REVISIONS.STATE.eq(DRAFT)))
                .leftJoin(current).on(current.ID.eq(MODELS.CURRENT_REVISION_ID))
                .where(MODELS.OWNER_ID.eq(owner.toString()));
    }

    private static LibraryModel view(String id, String title, String description, String author, String sourceUrl,
            String license, long createdAt, long updatedAt, String draftId, Integer revision, String base) {
        return new LibraryModel(UUID.fromString(id), title, description, author, sourceUrl, license, createdAt, updatedAt,
                draftId == null ? null : UUID.fromString(draftId), null, List.of(), List.of(), false, revision, base == null ? null : UUID.fromString(base));
    }
}
