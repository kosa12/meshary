package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class BackupNotFoundException extends MesharyException {

    public BackupNotFoundException() {
        super(HttpStatus.NOT_FOUND, "backup_not_found", "That backup was not found.");
    }
}
