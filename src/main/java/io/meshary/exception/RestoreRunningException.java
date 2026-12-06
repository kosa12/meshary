package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class RestoreRunningException extends MesharyException {

    public RestoreRunningException() {
        super(HttpStatus.CONFLICT, "restore_running", "A restore is already in progress.");
    }
}
