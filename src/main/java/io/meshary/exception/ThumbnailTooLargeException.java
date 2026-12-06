package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class ThumbnailTooLargeException extends MesharyException {

    public ThumbnailTooLargeException() {
        super(HttpStatus.CONTENT_TOO_LARGE, "thumbnail_too_large", "The thumbnail exceeds the 1 MiB size limit.");
    }
}
