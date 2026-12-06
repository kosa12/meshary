package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class InvalidSearchException extends PrintoryException {

    public InvalidSearchException() {
        super(HttpStatus.BAD_REQUEST, "invalid_search", "Search text can be at most 200 characters.");
    }
}
