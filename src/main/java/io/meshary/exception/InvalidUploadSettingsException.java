package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class InvalidUploadSettingsException extends MesharyException {

    public InvalidUploadSettingsException(String message) {
        super(HttpStatus.BAD_REQUEST, "invalid_upload_settings", message);
    }
}
