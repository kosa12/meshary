package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class UploadBusyException extends MesharyException {

    public UploadBusyException() {
        super(HttpStatus.TOO_MANY_REQUESTS, "uploads_busy", "All upload slots are in use. Try again shortly.");
    }
}
