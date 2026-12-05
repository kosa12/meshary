package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class BlobNotFoundException extends PrintoryException {

    public BlobNotFoundException() {
        super(HttpStatus.NOT_FOUND, "blob_not_found", "The requested file is unavailable.");
    }
}
