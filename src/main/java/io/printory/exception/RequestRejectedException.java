package io.printory.exception;

import org.springframework.http.HttpStatusCode;

final class RequestRejectedException extends PrintoryException {

    RequestRejectedException(HttpStatusCode status) {
        this(status, detailsFor(status.value()));
    }

    private RequestRejectedException(HttpStatusCode status, Details details) {
        super(status, details.code(), details.message());
    }

    private static Details detailsFor(int status) {
        return switch (status) {
            case 400 -> new Details("invalid_request", "Check the request parameters and try again.");
            case 404 -> new Details("not_found", "The requested resource could not be found.");
            case 405 -> new Details("method_not_allowed", "This request method is unavailable for the resource.");
            case 406 -> new Details("response_format_unavailable", "The requested response format is unavailable.");
            case 413 -> new Details("request_too_large", "The request exceeds the allowed size.");
            case 415 -> new Details("unsupported_content_type", "The request format is unsupported.");
            default -> new Details("request_rejected", "Printory could not accept this request.");
        };
    }

    private record Details(String code, String message) {}
}
