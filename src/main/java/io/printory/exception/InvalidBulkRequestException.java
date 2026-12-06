package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class InvalidBulkRequestException extends PrintoryException {

    public InvalidBulkRequestException(String detail) {
        super(HttpStatus.BAD_REQUEST, "invalid_bulk_request", detail);
    }
}
