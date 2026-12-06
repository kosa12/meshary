package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class SetupClosedException extends MesharyException {

    public SetupClosedException() {
        super(HttpStatus.CONFLICT, "setup_closed", "Initial setup is already complete");
    }
}
