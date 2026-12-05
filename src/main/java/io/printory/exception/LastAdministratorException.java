package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class LastAdministratorException extends PrintoryException {

    public LastAdministratorException() {
        super(HttpStatus.CONFLICT, "last_administrator", "At least one administrator must remain enabled.");
    }
}
