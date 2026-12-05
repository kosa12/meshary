package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class SelfDisableException extends PrintoryException {

    public SelfDisableException() {
        super(HttpStatus.FORBIDDEN, "self_disable_not_allowed", "You cannot disable your own account.");
    }
}
