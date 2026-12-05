package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class AccountNotFoundException extends PrintoryException {

    public AccountNotFoundException() {
        super(HttpStatus.NOT_FOUND, "account_not_found", "The requested account could not be found.");
    }
}
