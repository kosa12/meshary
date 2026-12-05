package io.printory.exception;

import org.springframework.http.HttpStatus;

public final class AdminStatisticsUnavailableException extends PrintoryException {

    public AdminStatisticsUnavailableException(Throwable cause) {
        super(HttpStatus.SERVICE_UNAVAILABLE, "admin_statistics_unavailable",
                "Printory could not read the library statistics. Try again shortly.");
        initCause(cause);
    }
}
