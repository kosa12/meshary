package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class UploadBusyException extends PrintoryException {

    public UploadBusyException() {
        super(HttpStatus.TOO_MANY_REQUESTS, "uploads_busy", "All upload slots are in use. Try again shortly.");
    }
}
