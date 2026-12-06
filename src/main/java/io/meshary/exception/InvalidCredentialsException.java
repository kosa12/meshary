package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class InvalidCredentialsException extends MesharyException {

    public InvalidCredentialsException() {
        super(HttpStatus.UNAUTHORIZED, "invalid_credentials", "The username or password was incorrect.");
    }
}
