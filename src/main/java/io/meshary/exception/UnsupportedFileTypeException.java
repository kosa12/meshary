package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class UnsupportedFileTypeException extends MesharyException {

    public UnsupportedFileTypeException() {
        super(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported_file_type", "This file extension is not supported.");
    }
}
