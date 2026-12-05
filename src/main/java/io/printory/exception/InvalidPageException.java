package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class InvalidPageException extends PrintoryException {

    public InvalidPageException() {
        super(HttpStatus.BAD_REQUEST, "invalid_page", "Use a page number of zero or greater and a page size from 1 to 50.");
    }
}
