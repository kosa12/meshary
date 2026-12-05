package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class ModelNotFoundException extends PrintoryException {

    public ModelNotFoundException() {
        super(HttpStatus.NOT_FOUND, "model_not_found", "The requested model could not be found.");
    }
}
