package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class InvalidUploadException extends PrintoryException {

    public InvalidUploadException(String message) {
        super(HttpStatus.BAD_REQUEST, "invalid_upload", message);
    }
}
