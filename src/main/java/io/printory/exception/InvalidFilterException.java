package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class InvalidFilterException extends PrintoryException {

    public InvalidFilterException(String detail) {
        super(HttpStatus.BAD_REQUEST, "invalid_filter", detail);
    }
}
