package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class DraftNotFoundException extends PrintoryException {

    public DraftNotFoundException() {
        super(HttpStatus.NOT_FOUND, "draft_not_found", "The requested model draft could not be found.");
    }
}
