package io.meshary.exception;

import lombok.Getter;
import org.springframework.http.HttpStatusCode;

@Getter
public abstract class MesharyException extends RuntimeException {

    private final HttpStatusCode status;
    private final String code;

    protected MesharyException(HttpStatusCode status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
}
