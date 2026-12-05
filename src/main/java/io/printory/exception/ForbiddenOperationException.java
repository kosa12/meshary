package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class ForbiddenOperationException extends PrintoryException {

    public ForbiddenOperationException() {
        super(HttpStatus.FORBIDDEN, "operation_forbidden", "You do not have permission to perform this action.");
    }
}
