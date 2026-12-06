package io.meshary.exception;

import io.meshary.model.LabelKind;
import org.springframework.http.HttpStatus;

public final class LabelNameTakenException extends MesharyException {

    public LabelNameTakenException(LabelKind kind) {
        super(HttpStatus.CONFLICT, "label_name_taken", "You already have a " + kind.singular() + " with that name.");
    }
}
