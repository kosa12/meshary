package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class InvalidNewPasswordException extends MesharyException {

    public InvalidNewPasswordException() {
        super(HttpStatus.BAD_REQUEST, "invalid_new_password", "Use at least 12 characters and at most 72 UTF-8 bytes.");
    }
}
