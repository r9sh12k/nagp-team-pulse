package com.teampulse.web.error;

import org.springframework.http.HttpStatus;

import java.util.UUID;

/**
 * The concrete {@link ApiException} types used across TeamPulse services. Grouped in one file
 * because each is a one-liner and they are always used together.
 */
public final class ApiExceptions {

    private ApiExceptions() {
    }

    /**
     * 404. Also used for resources the caller must not know exist (privacy rule P1): a foreign
     * habit and a missing habit are indistinguishable to the caller.
     */
    public static final class ResourceNotFoundException extends ApiException {
        public ResourceNotFoundException(String resource, Object id) {
            super(HttpStatus.NOT_FOUND, "not-found", resource + " " + id + " was not found");
        }

        public static ResourceNotFoundException of(String resource, UUID id) {
            return new ResourceNotFoundException(resource, id);
        }
    }

    /** 403 for known-but-forbidden administrative operations (Backend.md §8.1). */
    public static final class ForbiddenOperationException extends ApiException {
        public ForbiddenOperationException(String detail) {
            super(HttpStatus.FORBIDDEN, "forbidden", detail);
        }
    }

    /** 409 when the request conflicts with the current state (e.g. invalid state transition). */
    public static final class ConflictException extends ApiException {
        public ConflictException(String detail) {
            super(HttpStatus.CONFLICT, "conflict", detail);
        }
    }

    /** 412 when {@code If-Match} does not match the current entity version. */
    public static final class PreconditionFailedException extends ApiException {
        public PreconditionFailedException(long expected, long actual) {
            super(HttpStatus.PRECONDITION_FAILED, "precondition-failed",
                    "Resource version is " + actual + " but If-Match was " + expected);
        }
    }

    /** 428 when a required precondition header ({@code If-Match}, {@code Idempotency-Key}) is missing. */
    public static final class PreconditionRequiredException extends ApiException {
        public PreconditionRequiredException(String header) {
            super(HttpStatus.PRECONDITION_REQUIRED, "precondition-required", "Header " + header + " is required");
        }
    }

    /** 422 when an idempotency key is reused with a different request body. */
    public static final class IdempotencyKeyReusedException extends ApiException {
        public IdempotencyKeyReusedException() {
            super(HttpStatus.UNPROCESSABLE_CONTENT, "idempotency-key-reused",
                    "Idempotency-Key was already used with a different request body");
        }
    }

    /** 400 for semantically invalid input that Bean Validation cannot express (e.g. cross-field rules). */
    public static final class InvalidRequestException extends ApiException {
        private final String field;

        public InvalidRequestException(String field, String detail) {
            super(HttpStatus.BAD_REQUEST, "invalid-request", detail);
            this.field = field;
        }

        /** The offending field, or {@code null} for whole-request errors. */
        public String field() {
            return field;
        }
    }

    /** 503 + Retry-After when a required downstream dependency is unavailable (resilience fallback). */
    public static final class DependencyUnavailableException extends ApiException {
        private final int retryAfterSeconds;

        public DependencyUnavailableException(String dependency, int retryAfterSeconds, Throwable cause) {
            super(HttpStatus.SERVICE_UNAVAILABLE, "dependency-unavailable",
                    dependency + " is temporarily unavailable", cause);
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public int retryAfterSeconds() {
            return retryAfterSeconds;
        }
    }
}
