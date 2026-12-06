package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class ThumbnailStorageException extends MesharyException {

    public ThumbnailStorageException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "thumbnail_storage_unavailable", "Meshary could not access thumbnail storage.");
        initCause(cause);
    }
}
