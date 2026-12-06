package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class UnexpectedServerException extends MesharyException {

    public UnexpectedServerException(Throwable cause) {
        super(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error", "Meshary could not complete the request.");
        initCause(cause);
    }
}
