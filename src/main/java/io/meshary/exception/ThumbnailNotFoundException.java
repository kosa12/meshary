package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class ThumbnailNotFoundException extends MesharyException {

    public ThumbnailNotFoundException() {
        super(HttpStatus.NOT_FOUND, "thumbnail_not_found", "This model has no available thumbnail.");
    }
}
