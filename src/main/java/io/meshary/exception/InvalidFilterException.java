package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class InvalidFilterException extends MesharyException {

    public InvalidFilterException(String detail) {
        super(HttpStatus.BAD_REQUEST, "invalid_filter", detail);
    }
}
