package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class QuotaExceededException extends MesharyException {

    public QuotaExceededException(long used, long quota) {
        super(HttpStatus.CONTENT_TOO_LARGE, "quota_exceeded", "Your storage quota is full: " + used + " of " + quota
                + " bytes are in use. Remove files you no longer need, or ask an administrator for more space.");
    }
}
