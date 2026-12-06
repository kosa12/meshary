package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class InvalidMeshColorException extends MesharyException {

    public InvalidMeshColorException() {
        super(HttpStatus.BAD_REQUEST, "invalid_mesh_color", "Use a color in the form #rrggbb");
    }
}
