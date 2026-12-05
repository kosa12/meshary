package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class TooManyRequestsException extends PrintoryException {

    public TooManyRequestsException() {
        super(HttpStatus.TOO_MANY_REQUESTS, "too_many_requests", "Too many requests. Try again in a minute.");
    }
}
