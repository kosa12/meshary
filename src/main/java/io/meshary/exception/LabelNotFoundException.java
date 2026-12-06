package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class LabelNotFoundException extends MesharyException {

    public LabelNotFoundException() {
        super(HttpStatus.NOT_FOUND, "label_not_found", "That collection or tag does not exist.");
    }
}
