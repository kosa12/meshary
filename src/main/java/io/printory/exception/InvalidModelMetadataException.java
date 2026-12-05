package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class InvalidModelMetadataException extends PrintoryException {

    public InvalidModelMetadataException(String detail) {
        super(HttpStatus.BAD_REQUEST, "invalid_model_metadata", detail);
    }
}
