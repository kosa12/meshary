package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class UnexpectedServerException extends PrintoryException {

    public UnexpectedServerException(Throwable cause) {
        super(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error", "Printory could not complete the request.");
        initCause(cause);
    }
}
