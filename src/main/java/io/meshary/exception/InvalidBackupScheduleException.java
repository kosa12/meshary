package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class InvalidBackupScheduleException extends MesharyException {

    public InvalidBackupScheduleException(String message) {
        super(HttpStatus.BAD_REQUEST, "invalid_backup_schedule", message);
    }
}
