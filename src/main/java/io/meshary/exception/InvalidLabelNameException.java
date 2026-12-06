package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class InvalidLabelNameException extends MesharyException {

    public InvalidLabelNameException(String detail) {
        super(HttpStatus.BAD_REQUEST, "invalid_label_name", detail);
    }
}
