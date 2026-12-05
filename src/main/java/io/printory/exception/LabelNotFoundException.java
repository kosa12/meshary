package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class LabelNotFoundException extends PrintoryException {

    public LabelNotFoundException() {
        super(HttpStatus.NOT_FOUND, "label_not_found", "That collection or tag does not exist.");
    }
}
