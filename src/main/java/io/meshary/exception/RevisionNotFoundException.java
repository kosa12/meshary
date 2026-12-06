package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class RevisionNotFoundException extends MesharyException {

    public RevisionNotFoundException() {
        super(HttpStatus.NOT_FOUND, "revision_not_found", "The requested published revision could not be found.");
    }
}
