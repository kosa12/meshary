package io.printory.service;

import io.printory.exception.InvalidModelMetadataException;
import io.printory.exception.InvalidPageException;
import io.printory.exception.ModelNotFoundException;
import io.printory.model.LibraryModel;
import io.printory.model.ModelMetadata;
import io.printory.model.ModelPage;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.Record9;
import org.jooq.Records;
import org.jooq.SelectConditionStep;
import org.springframework.stereotype.Service;

import static io.printory.database.generated.Tables.MODELS;
import static io.printory.database.generated.Tables.REVISIONS;
import static org.jooq.impl.DSL.greatest;
import static org.jooq.impl.DSL.val;

@Service
@RequiredArgsConstructor
public class ModelLibrary {

    private static final String DRAFT = "DRAFT";
    private final DSLContext database;

    public ModelPage list(UUID owner, int page, int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw new InvalidPageException();
        }
        var models = byOwner(database, owner).orderBy(MODELS.UPDATED_AT.desc(), MODELS.ID)
                .limit(size + 1).offset((long) page * size).fetch(Records.mapping(ModelLibrary::view));
        return new ModelPage(List.copyOf(models.subList(0, Math.min(models.size(), size))), models.size() > size);
    }

    public LibraryModel get(UUID owner, UUID id) {
        return find(database, owner, id);
    }

    public LibraryModel create(UUID owner, ModelMetadata input) {
        var metadata = validate(input);
        var id = UUID.randomUUID();
        var now = System.currentTimeMillis();
        return database.transactionResult(configuration -> {
            var sql = configuration.dsl();
            sql.insertInto(MODELS, MODELS.ID, MODELS.OWNER_ID, MODELS.TITLE, MODELS.DESCRIPTION, MODELS.AUTHOR,
                            MODELS.SOURCE_URL, MODELS.LICENSE, MODELS.CREATED_AT, MODELS.UPDATED_AT)
                    .values(id.toString(), owner.toString(), metadata.title(), metadata.description(), metadata.author(),
                            metadata.sourceUrl(), metadata.license(), now, now).execute();
            sql.insertInto(REVISIONS, REVISIONS.ID, REVISIONS.MODEL_ID, REVISIONS.STATE, REVISIONS.CREATED_AT)
                    .values(UUID.randomUUID().toString(), id.toString(), DRAFT, now).execute();
            return find(sql, owner, id);
        });
    }

    public LibraryModel update(UUID owner, UUID id, ModelMetadata input) {
        var metadata = validate(input);
        return database.transactionResult(configuration -> {
            var sql = configuration.dsl();
            var changed = sql.update(MODELS).set(MODELS.TITLE, metadata.title())
                    .set(MODELS.DESCRIPTION, metadata.description()).set(MODELS.AUTHOR, metadata.author())
                    .set(MODELS.SOURCE_URL, metadata.sourceUrl()).set(MODELS.LICENSE, metadata.license())
                    .set(MODELS.UPDATED_AT, greatest(MODELS.UPDATED_AT, val(System.currentTimeMillis())))
                    .where(MODELS.OWNER_ID.eq(owner.toString()).and(MODELS.ID.eq(id.toString()))).execute();
            if (changed == 0) {
                throw new ModelNotFoundException();
            }
            return find(sql, owner, id);
        });
    }

    public void delete(UUID owner, UUID id) {
        if (database.deleteFrom(MODELS).where(MODELS.OWNER_ID.eq(owner.toString()).and(MODELS.ID.eq(id.toString())))
                .execute() == 0) {
            throw new ModelNotFoundException();
        }
    }

    private static LibraryModel find(DSLContext sql, UUID owner, UUID id) {
        return byOwner(sql, owner).and(MODELS.ID.eq(id.toString())).fetchOptional(Records.mapping(ModelLibrary::view))
                .orElseThrow(ModelNotFoundException::new);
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
                draftId == null ? null : UUID.fromString(draftId));
    }

    static ModelMetadata validate(ModelMetadata input) {
        var title = clean(input.title(), 120, "Title");
        if (title == null) {
            throw new InvalidModelMetadataException("Enter a model title.");
        }
        var source = clean(input.sourceUrl(), 2048, "Source URL");
        if (source != null) {
            validateSourceUrl(source);
        }
        return new ModelMetadata(title, clean(input.description(), 4000, "Description"),
                clean(input.author(), 120, "Author"), source, clean(input.license(), 120, "License"));
    }

    private static String clean(String value, int limit, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        var trimmed = value.strip();
        if (trimmed.length() > limit || trimmed.indexOf('\0') >= 0) {
            throw new InvalidModelMetadataException(field + " must be valid text of at most " + limit + " characters.");
        }
        return trimmed;
    }

    private static void validateSourceUrl(String source) {
        var error = "Use an absolute HTTP or HTTPS source URL without credentials.";
        try {
            var uri = new URI(source);
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null) {
                throw new InvalidModelMetadataException(error);
            }
        } catch (URISyntaxException ignored) {
            throw new InvalidModelMetadataException(error);
        }
    }
}
