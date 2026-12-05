package io.printory.exception;

import java.util.UUID;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
@Slf4j
class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(PrintoryException.class)
    ProblemDetail handle(PrintoryException failure) {
        var problem = ProblemDetail.forStatusAndDetail(failure.getStatus(), failure.getMessage());
        problem.setProperty("code", failure.getCode());
        if (failure instanceof UnexpectedServerException) {
            var reference = UUID.randomUUID().toString();
            problem.setProperty("reference", reference);
            log.error("Unhandled request failure {} ({})", reference, failure.getCause().getClass().getName());
        }
        return problem;
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception failure) {
        return handle(new UnexpectedServerException(failure));
    }

    @Override
    protected @Nullable ResponseEntity<Object> handleExceptionInternal(@NonNull Exception failure, @Nullable Object body,
                                                                       @NonNull HttpHeaders headers, HttpStatusCode status,
                                                                       @NonNull WebRequest request) {
        var problem = status.is5xxServerError()
                ? handleUnexpected(failure)
                : handle(new RequestRejectedException(status));
        problem.setStatus(status.value());
        return super.handleExceptionInternal(failure, problem, headers, status, request);
    }
}
