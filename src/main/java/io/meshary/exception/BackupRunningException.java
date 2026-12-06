package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class BackupRunningException extends MesharyException {

    public BackupRunningException() {
        super(HttpStatus.CONFLICT, "backup_running", "A backup is already running.");
    }
}
