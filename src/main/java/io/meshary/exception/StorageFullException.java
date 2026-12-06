package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class StorageFullException extends MesharyException {

    public StorageFullException(Throwable cause) {
        super(HttpStatus.INSUFFICIENT_STORAGE, "storage_full",
                "Meshary has run out of disk space. Free up space on the data volume and try again; nothing already stored was changed.");
        initCause(cause);
    }
}
