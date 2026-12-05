package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class InvalidThumbnailException extends PrintoryException {

    public InvalidThumbnailException(String detail) {
        super(HttpStatus.BAD_REQUEST, "invalid_thumbnail", detail);
    }
}
