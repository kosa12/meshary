package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class ForbiddenOperationException extends MesharyException {

    public ForbiddenOperationException() {
        super(HttpStatus.FORBIDDEN, "operation_forbidden", "You do not have permission to perform this action.");
    }
}
