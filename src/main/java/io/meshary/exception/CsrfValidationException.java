package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class CsrfValidationException extends MesharyException {

    public CsrfValidationException() {
        super(HttpStatus.FORBIDDEN, "csrf_validation_failed", "Your security token is missing or expired. Refresh and try again.");
    }
}
