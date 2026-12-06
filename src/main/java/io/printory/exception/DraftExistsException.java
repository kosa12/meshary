package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class DraftExistsException extends PrintoryException {

    public DraftExistsException() {
        super(HttpStatus.CONFLICT, "draft_exists", "This model already has a draft. Publish it or keep editing it.");
    }
}
