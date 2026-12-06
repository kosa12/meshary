package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class BlobNotFoundException extends MesharyException {

    public BlobNotFoundException() {
        super(HttpStatus.NOT_FOUND, "blob_not_found", "The requested file is unavailable.");
    }
}
