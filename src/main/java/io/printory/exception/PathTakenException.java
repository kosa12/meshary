package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class PathTakenException extends PrintoryException {

    public PathTakenException() {
        super(HttpStatus.CONFLICT, "path_taken",
                "This draft already has a file at that path. Remove it first to replace it, or use another path.");
    }
}
