package io.printory.exception;

import lombok.Getter;
import org.springframework.http.HttpStatusCode;

@Getter
public abstract class PrintoryException extends RuntimeException {

    private final HttpStatusCode status;
    private final String code;

    protected PrintoryException(HttpStatusCode status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
}
