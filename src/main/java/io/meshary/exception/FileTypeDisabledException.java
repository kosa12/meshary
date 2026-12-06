package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class FileTypeDisabledException extends MesharyException {

    public FileTypeDisabledException() {
        super(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "file_type_disabled", "An administrator has turned off uploads of this file type.");
    }
}
