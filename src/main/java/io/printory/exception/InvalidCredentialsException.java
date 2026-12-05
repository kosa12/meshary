package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class InvalidCredentialsException extends PrintoryException {

    public InvalidCredentialsException() {
        super(HttpStatus.UNAUTHORIZED, "invalid_credentials", "The username or password was incorrect.");
    }
}
