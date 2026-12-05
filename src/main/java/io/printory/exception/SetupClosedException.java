package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class SetupClosedException extends PrintoryException {

    public SetupClosedException() {
        super(HttpStatus.CONFLICT, "setup_closed", "Initial setup is already complete");
    }
}
