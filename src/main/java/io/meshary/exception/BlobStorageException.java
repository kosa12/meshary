package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class BlobStorageException extends MesharyException {

    public BlobStorageException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "blob_storage_unavailable", "Meshary could not access file storage.");
        initCause(cause);
    }
}
