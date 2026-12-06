package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class EmptyRevisionException extends PrintoryException {

    public EmptyRevisionException() {
        super(HttpStatus.CONFLICT, "revision_empty", "Add at least one file before publishing.");
    }
}
