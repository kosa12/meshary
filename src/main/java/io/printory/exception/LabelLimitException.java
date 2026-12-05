package io.printory.exception;

import io.printory.model.LabelKind;
import org.springframework.http.HttpStatus;

public final class LabelLimitException extends PrintoryException {

    public LabelLimitException(LabelKind kind, int limit) {
        super(HttpStatus.CONFLICT, "label_limit_reached", "You can keep at most " + limit + " " + kind.singular()
                + "s" + ". Delete one first.");
    }
}
