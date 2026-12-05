package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class UsernameTakenException extends PrintoryException {

    public UsernameTakenException() {
        super(HttpStatus.CONFLICT, "username_taken", "That username is already in use.");
    }
}
