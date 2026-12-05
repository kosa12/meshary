package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class DraftFileNotFoundException extends PrintoryException {

    public DraftFileNotFoundException() {
        super(HttpStatus.NOT_FOUND, "draft_file_not_found", "The requested draft file could not be found.");
    }
}
