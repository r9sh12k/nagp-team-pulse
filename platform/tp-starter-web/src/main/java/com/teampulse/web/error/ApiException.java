package com.teampulse.web.error;

import org.springframework.http.HttpStatus;

/**
 * Base class of all expected, client-visible failures. Each subclass maps to exactly one HTTP status
 * and a stable problem {@code type} slug, rendered as RFC 9457 Problem Details by
 * {@link ProblemDetailsExceptionHandler} (ADR-029).
 *
 * <p>Unexpected failures must <em>not</em> use this hierarchy: they surface as a generic 500 without
 * internal details.
 */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String typeSlug;

    protected ApiException(HttpStatus status, String typeSlug, String detail) {
        super(detail);
        this.status = status;
        this.typeSlug = typeSlug;
    }

    protected ApiException(HttpStatus status, String typeSlug, String detail, Throwable cause) {
        super(detail, cause);
        this.status = status;
        this.typeSlug = typeSlug;
    }

    public HttpStatus status() {
        return status;
    }

    /** Stable machine-readable error type, appended to the problem type base URI. */
    public String typeSlug() {
        return typeSlug;
    }
}
