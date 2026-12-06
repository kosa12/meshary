package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class AuthenticationRequiredException extends MesharyException {

    public AuthenticationRequiredException() {
        super(HttpStatus.UNAUTHORIZED, "authentication_required", "Sign in to continue.");
    }
}
