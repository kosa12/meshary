package io.meshary.exception;

import org.springframework.http.HttpStatus;

public final class AdminStatisticsUnavailableException extends MesharyException {

    public AdminStatisticsUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "admin_statistics_unavailable",
                "Meshary could not read the library statistics. Try again shortly.");
        initCause(cause);
    }
}
