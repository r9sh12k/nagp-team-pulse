package com.teampulse.web.pagination;

import com.teampulse.web.error.ApiExceptions.InvalidRequestException;

/**
 * Validated paging parameters {@code ?limit=20&cursor=...}. {@code limit} is capped at
 * {@value #MAX_LIMIT}; invalid values are rejected rather than silently clamped (Backend.md §8.1).
 *
 * @param limit  page size, 1..{@value #MAX_LIMIT}
 * @param cursor decoded cursor, or {@code null} for the first page
 */
public record PageQuery(int limit, Cursor cursor) {

    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 100;

    /** Parses raw request parameters. */
    public static PageQuery of(Integer limit, String cursor) {
        int effectiveLimit = limit == null ? DEFAULT_LIMIT : limit;
        if (effectiveLimit < 1 || effectiveLimit > MAX_LIMIT) {
            throw new InvalidRequestException("limit", "limit must be between 1 and " + MAX_LIMIT);
        }
        Cursor decoded = cursor == null || cursor.isBlank() ? null : Cursor.decode(cursor);
        return new PageQuery(effectiveLimit, decoded);
    }

    /** Rows to fetch: one more than the page size to detect whether a next page exists. */
    public int fetchSize() {
        return limit + 1;
    }
}
