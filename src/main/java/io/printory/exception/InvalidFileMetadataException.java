package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class InvalidFileMetadataException extends PrintoryException {

    public InvalidFileMetadataException(String detail) {
        super(HttpStatus.BAD_REQUEST, "invalid_file_metadata", detail);
    }
}
