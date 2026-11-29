package com.teampulse.web.pagination;

import java.util.List;
import java.util.function.Function;

/**
 * Uniform list response {@code { "items": [...], "nextCursor": "..." }} used by every list endpoint
 * so the SPA's shared table components bind to one shape (ADR-029).
 *
 * @param items      the page content
 * @param nextCursor cursor for the next page, or {@code null} on the last page
 */
public record CursorPage<T>(List<T> items, String nextCursor) {

    public CursorPage {
        items = List.copyOf(items);
    }

    /**
     * Builds a page from a query that fetched {@code limit + 1} rows: the extra row only signals that
     * another page exists and is dropped from the result.
     *
     * @param rows          up to {@code limit + 1} rows in the stable sort order
     * @param limit         requested page size
     * @param cursorOfRow   extracts the keyset cursor of a row
     * @param mapper        maps a row to its API representation
     */
    public static <R, T> CursorPage<T> fromOverfetch(List<R> rows, int limit, Function<R, Cursor> cursorOfRow,
                                                     Function<R, T> mapper) {
        boolean hasMore = rows.size() > limit;
        List<R> pageRows = hasMore ? rows.subList(0, limit) : rows;
        String next = hasMore ? cursorOfRow.apply(pageRows.getLast()).encode() : null;
        return new CursorPage<>(pageRows.stream().map(mapper).toList(), next);
    }
}
