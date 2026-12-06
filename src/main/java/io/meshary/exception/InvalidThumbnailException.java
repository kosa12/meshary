package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class InvalidThumbnailException extends MesharyException {

    public InvalidThumbnailException(String detail) {
        super(HttpStatus.BAD_REQUEST, "invalid_thumbnail", detail);
    }
}
