package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class BackupNotConfiguredException extends MesharyException {

    public BackupNotConfiguredException() {
        super(HttpStatus.CONFLICT, "backup_directory_not_set", "Choose a backup folder first.");
    }
}
