package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class RevisionNotFoundException extends PrintoryException {

    public RevisionNotFoundException() {
        super(HttpStatus.NOT_FOUND, "revision_not_found", "The requested published revision could not be found.");
    }
}
