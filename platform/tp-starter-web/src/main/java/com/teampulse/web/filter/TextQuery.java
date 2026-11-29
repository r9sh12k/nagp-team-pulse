package com.teampulse.web.filter;

import com.teampulse.web.error.ApiExceptions.InvalidRequestException;

/** Validation for the free-text {@code q} filter: at least {@value #MIN_LENGTH} characters when present. */
public final class TextQuery {

    public static final int MIN_LENGTH = 2;
    public static final int MAX_LENGTH = 100;

    private TextQuery() {
    }

    /**
     * Returns the trimmed query, or {@code null} when absent.
     *
     * @throws InvalidRequestException if the query is too short or too long
     */
    public static String normalize(String q) {
        if (q == null || q.isBlank()) {
            return null;
        }
        String trimmed = q.trim();
        if (trimmed.length() < MIN_LENGTH || trimmed.length() > MAX_LENGTH) {
            throw new InvalidRequestException("q",
                    "q must be between " + MIN_LENGTH + " and " + MAX_LENGTH + " characters");
        }
        return trimmed;
    }

    /** Escapes LIKE wildcards so user input is matched literally. */
    public static String likePattern(String normalized) {
        String escaped = normalized.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped.toLowerCase(java.util.Locale.ROOT) + "%";
    }
}
