package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class PathTakenException extends MesharyException {

    public PathTakenException() {
        super(HttpStatus.CONFLICT, "path_taken",
                "This draft already has a file at that path. Choose Replace on the existing file or use another path.");
    }
}
