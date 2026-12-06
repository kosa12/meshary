package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class EmptyRevisionException extends MesharyException {

    public EmptyRevisionException() {
        super(HttpStatus.CONFLICT, "revision_empty", "Add at least one file before publishing.");
    }
}
