package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class SelfDisableException extends MesharyException {

    public SelfDisableException() {
        super(HttpStatus.FORBIDDEN, "self_disable_not_allowed", "You cannot disable your own account.");
    }
}
