package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class RestoreNotConfirmedException extends MesharyException {

    public RestoreNotConfirmedException() {
        super(HttpStatus.BAD_REQUEST, "restore_not_confirmed", "Type RESTORE to confirm.");
    }
}
