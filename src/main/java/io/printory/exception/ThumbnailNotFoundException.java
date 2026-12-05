package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class ThumbnailNotFoundException extends PrintoryException {

    public ThumbnailNotFoundException() {
        super(HttpStatus.NOT_FOUND, "thumbnail_not_found", "This model has no available thumbnail.");
    }
}
