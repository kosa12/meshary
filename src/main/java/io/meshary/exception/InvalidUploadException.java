package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class InvalidUploadException extends MesharyException {

    public InvalidUploadException(String message) {
        super(HttpStatus.BAD_REQUEST, "invalid_upload", message);
    }
}
