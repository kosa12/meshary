package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class BlobStorageException extends PrintoryException {

    public BlobStorageException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "blob_storage_unavailable", "Printory could not access file storage.");
        initCause(cause);
    }
}
