package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class DraftFileNotFoundException extends MesharyException {

    public DraftFileNotFoundException() {
        super(HttpStatus.NOT_FOUND, "draft_file_not_found", "The requested draft file could not be found.");
    }
}
