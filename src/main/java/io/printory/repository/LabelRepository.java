package io.printory.repository;

import io.printory.exception.LabelNameTakenException;
import io.printory.model.Ids;
import io.printory.model.LabelKind;
import io.printory.model.LabelName;
import io.printory.model.LabelRef;
import io.printory.model.LabelSummary;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.exception.IntegrityConstraintViolationException;
import org.springframework.stereotype.Repository;

import static io.printory.database.generated.Tables.LABELS;
import static io.printory.database.generated.Tables.MODELS;
import static io.printory.database.generated.Tables.MODEL_LABELS;
import static org.jooq.impl.DSL.count;
import static org.jooq.impl.DSL.selectOne;
import static org.jooq.impl.DSL.val;

@Repository
@RequiredArgsConstructor
public class LabelRepository {

    public enum Assignment { ASSIGNED, ALREADY_ASSIGNED, NOT_FOUND }

    public record Memberships(List<LabelRef> collections, List<LabelRef> tags) {}

    private final DSLContext database;

    public List<LabelSummary> list(UUID owner, LabelKind kind) {
        return database.select(LABELS.ID, LABELS.NAME, count(MODEL_LABELS.MODEL_ID), LABELS.CREATED_AT, LABELS.UPDATED_AT)
                .from(LABELS).leftJoin(MODEL_LABELS).on(MODEL_LABELS.LABEL_ID.eq(LABELS.ID)
                        .and(MODEL_LABELS.OWNER_ID.eq(LABELS.OWNER_ID)))
                .where(LABELS.OWNER_ID.eq(owner.toString()).and(LABELS.KIND.eq(kind.name())))
                .groupBy(LABELS.ID, LABELS.NAME, LABELS.NORMALIZED_NAME, LABELS.CREATED_AT, LABELS.UPDATED_AT)
                .orderBy(LABELS.NORMALIZED_NAME, LABELS.ID)
                .fetch(row -> new LabelSummary(UUID.fromString(row.value1()), row.value2(), row.value3(), row.value4(),
                        row.value5()));
    }

    public int countOf(UUID owner, LabelKind kind) {
        return database.fetchCount(LABELS, LABELS.OWNER_ID.eq(owner.toString()).and(LABELS.KIND.eq(kind.name())));
    }

    public LabelSummary create(UUID owner, LabelKind kind, LabelName name) {
        var id = Ids.next();
        var now = System.currentTimeMillis();
        try {
            database.insertInto(LABELS, LABELS.ID, LABELS.OWNER_ID, LABELS.KIND, LABELS.NAME, LABELS.NORMALIZED_NAME,
                    LABELS.CREATED_AT, LABELS.UPDATED_AT)
                    .values(id.toString(), owner.toString(), kind.name(), name.display(), name.key(), now, now).execute();
        } catch (IntegrityConstraintViolationException duplicate) {
            throw new LabelNameTakenException(kind);
        }
        return new LabelSummary(id, name.display(), 0, now, now);
    }

    public Optional<LabelSummary> rename(UUID owner, LabelKind kind, UUID id, LabelName name) {
        try {
            var changed = database.update(LABELS).set(LABELS.NAME, name.display()).set(LABELS.NORMALIZED_NAME, name.key())
                    .set(LABELS.UPDATED_AT, System.currentTimeMillis()).where(scoped(owner, kind, id)).execute();
            return changed == 0 ? Optional.empty() : list(owner, kind).stream().filter(label -> label.id().equals(id)).findFirst();
        } catch (IntegrityConstraintViolationException duplicate) {
            throw new LabelNameTakenException(kind);
        }
    }

    public boolean exists(UUID owner, LabelKind kind, UUID id) {
        return database.fetchExists(selectOne().from(LABELS).where(scoped(owner, kind, id)));
    }

    public boolean delete(UUID owner, LabelKind kind, UUID id) {
        return database.deleteFrom(LABELS).where(scoped(owner, kind, id)).execute() == 1;
    }

    public Assignment assign(UUID owner, LabelKind kind, UUID model, UUID label) {
        var inserted = database.insertInto(MODEL_LABELS, MODEL_LABELS.MODEL_ID, MODEL_LABELS.LABEL_ID, MODEL_LABELS.OWNER_ID,
                        MODEL_LABELS.CREATED_AT)
                .select(database.select(MODELS.ID, LABELS.ID, MODELS.OWNER_ID, val(System.currentTimeMillis()))
                        .from(MODELS).join(LABELS).on(LABELS.OWNER_ID.eq(MODELS.OWNER_ID))
                        .where(MODELS.OWNER_ID.eq(owner.toString()).and(MODELS.ID.eq(model.toString()))
                                .and(LABELS.ID.eq(label.toString())).and(LABELS.KIND.eq(kind.name()))))
                .onConflict(MODEL_LABELS.MODEL_ID, MODEL_LABELS.LABEL_ID).doNothing().execute();
        if (inserted > 0) {
            return Assignment.ASSIGNED;
        }
        var exists = database.fetchExists(selectOne().from(MODEL_LABELS).join(LABELS).on(LABELS.ID.eq(MODEL_LABELS.LABEL_ID)
                .and(LABELS.OWNER_ID.eq(MODEL_LABELS.OWNER_ID)))
                .where(MODEL_LABELS.OWNER_ID.eq(owner.toString()).and(MODEL_LABELS.MODEL_ID.eq(model.toString()))
                        .and(MODEL_LABELS.LABEL_ID.eq(label.toString())).and(LABELS.KIND.eq(kind.name()))));
        return exists ? Assignment.ALREADY_ASSIGNED : Assignment.NOT_FOUND;
    }

    /** Returns false when the model or label is not the caller's; removing a missing membership succeeds. */
    public boolean unassign(UUID owner, LabelKind kind, UUID model, UUID label) {
        var scopedModel = database.fetchExists(selectOne().from(MODELS)
                .where(MODELS.OWNER_ID.eq(owner.toString()).and(MODELS.ID.eq(model.toString()))));
        var scopedLabel = database.fetchExists(selectOne().from(LABELS).where(scoped(owner, kind, label)));
        if (!scopedModel || !scopedLabel) {
            return false;
        }
        database.deleteFrom(MODEL_LABELS).where(MODEL_LABELS.OWNER_ID.eq(owner.toString())
                .and(MODEL_LABELS.MODEL_ID.eq(model.toString())).and(MODEL_LABELS.LABEL_ID.eq(label.toString()))).execute();
        return true;
    }

    public Map<UUID, Memberships> memberships(UUID owner, Collection<UUID> models) {
        var found = new HashMap<UUID, Memberships>();
        if (models.isEmpty()) {
            return found;
        }
        database.select(MODEL_LABELS.MODEL_ID, LABELS.ID, LABELS.NAME, LABELS.KIND)
                .from(MODEL_LABELS).join(LABELS).on(LABELS.ID.eq(MODEL_LABELS.LABEL_ID)
                        .and(LABELS.OWNER_ID.eq(MODEL_LABELS.OWNER_ID)))
                .where(MODEL_LABELS.OWNER_ID.eq(owner.toString())
                        .and(MODEL_LABELS.MODEL_ID.in(models.stream().map(UUID::toString).toList())))
                .orderBy(LABELS.NORMALIZED_NAME, LABELS.ID).fetch().forEach(row -> {
                    var memberships = found.computeIfAbsent(UUID.fromString(row.value1()),
                            _ -> new Memberships(new java.util.ArrayList<>(), new java.util.ArrayList<>()));
                    var ref = new LabelRef(UUID.fromString(row.value2()), row.value3());
                    (LabelKind.valueOf(row.value4()) == LabelKind.TAG ? memberships.tags() : memberships.collections()).add(ref);
                });
        return found;
    }

    private static org.jooq.Condition scoped(UUID owner, LabelKind kind, UUID id) {
        return LABELS.OWNER_ID.eq(owner.toString()).and(LABELS.KIND.eq(kind.name())).and(LABELS.ID.eq(id.toString()));
    }
}
