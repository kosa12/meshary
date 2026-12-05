package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class ThumbnailStorageException extends PrintoryException {

    public ThumbnailStorageException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "thumbnail_storage_unavailable", "Printory could not access thumbnail storage.");
        initCause(cause);
    }
}
