package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class InvalidAccountDetailsException extends PrintoryException {

    public InvalidAccountDetailsException() {
        super(HttpStatus.BAD_REQUEST, "invalid_account_details",
                "Use a 3–32 character username and a password of at least 12 characters and at most 72 UTF-8 bytes");
    }
}
