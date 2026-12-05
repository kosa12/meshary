package io.printory.exception;

import io.printory.model.LabelKind;
import org.springframework.http.HttpStatus;

public final class LabelNameTakenException extends PrintoryException {

    public LabelNameTakenException(LabelKind kind) {
        super(HttpStatus.CONFLICT, "label_name_taken", "You already have a " + kind.singular() + " with that name.");
    }
}
