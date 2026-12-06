package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class LastAdministratorException extends MesharyException {

    public LastAdministratorException() {
        super(HttpStatus.CONFLICT, "last_administrator", "At least one administrator must remain enabled.");
    }
}
