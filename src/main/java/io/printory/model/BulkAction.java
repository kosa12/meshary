package io.printory.model;

import io.printory.exception.InvalidBulkRequestException;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

public enum BulkAction {
    ADD_COLLECTION(LabelKind.COLLECTION), REMOVE_COLLECTION(LabelKind.COLLECTION),
    ADD_TAG(LabelKind.TAG), REMOVE_TAG(LabelKind.TAG), FAVORITE(null), UNFAVORITE(null), DELETE(null);

    private final @Nullable LabelKind kind;

    BulkAction(@Nullable LabelKind kind) {
        this.kind = kind;
    }

    /** The kind of label the action needs, or null when it takes no label. */
    public @Nullable LabelKind labelKind() {
        return kind;
    }

    public static BulkAction parse(String value) {
        try {
            return valueOf(value == null ? "" : value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new InvalidBulkRequestException("Choose a bulk action: add or remove a collection or tag, favorite, unfavorite or delete.");
        }
    }
}
