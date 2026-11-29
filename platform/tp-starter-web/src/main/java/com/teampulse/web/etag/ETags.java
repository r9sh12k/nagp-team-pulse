package com.teampulse.web.etag;

import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import com.teampulse.web.error.ApiExceptions.PreconditionFailedException;
import com.teampulse.web.error.ApiExceptions.PreconditionRequiredException;
import org.springframework.http.HttpHeaders;

/**
 * Optimistic-concurrency helpers: {@code ETag} = entity version, {@code If-Match} required on
 * PUT/PATCH, mismatch → 412 (Backend.md §8.1, ADR-012).
 */
public final class ETags {

    private ETags() {
    }

    /** Formats an entity version as a strong ETag, e.g. {@code "3"}. */
    public static String of(long version) {
        return "\"" + version + "\"";
    }

    /**
     * Parses a required {@code If-Match} header.
     *
     * @throws PreconditionRequiredException (428) if the header is missing
     * @throws InvalidRequestException       (400) if it is not a version ETag
     */
    public static long requireVersion(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PreconditionRequiredException(HttpHeaders.IF_MATCH);
        }
        String value = ifMatch.trim();
        if (value.startsWith("W/")) {
            value = value.substring(2);
        }
        value = value.replace("\"", "");
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            throw new InvalidRequestException(HttpHeaders.IF_MATCH, "If-Match must be an ETag returned by this API");
        }
    }

    /**
     * Verifies that the client's expected version matches the current one.
     *
     * @throws PreconditionFailedException (412) on mismatch
     */
    public static void verify(long expected, long actual) {
        if (expected != actual) {
            throw new PreconditionFailedException(expected, actual);
        }
    }
}
