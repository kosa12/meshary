package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class DuplicatePathsException extends MesharyException {

    public DuplicatePathsException(String path) {
        super(HttpStatus.CONFLICT, "duplicate_paths",
                "Two files share the path \"" + path + "\" (ignoring letter case). Remove one before publishing.");
    }
}
