package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class InvalidBackupDirectoryException extends MesharyException {

    public InvalidBackupDirectoryException(String message) {
        super(HttpStatus.BAD_REQUEST, "invalid_backup_directory", message);
    }
}
