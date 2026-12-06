package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class InvalidBulkRequestException extends MesharyException {

    public InvalidBulkRequestException(String detail) {
        super(HttpStatus.BAD_REQUEST, "invalid_bulk_request", detail);
    }
}
