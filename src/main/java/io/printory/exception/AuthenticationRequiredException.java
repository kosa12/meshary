package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class AuthenticationRequiredException extends PrintoryException {

    public AuthenticationRequiredException() {
        super(HttpStatus.UNAUTHORIZED, "authentication_required", "Sign in to continue.");
    }
}
