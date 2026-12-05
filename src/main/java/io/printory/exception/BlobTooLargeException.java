package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class BlobTooLargeException extends PrintoryException {

    public BlobTooLargeException(long limit) {
        super(HttpStatus.CONTENT_TOO_LARGE, "blob_too_large", "The file exceeds the limit of " + limit + " bytes.");
    }
}
