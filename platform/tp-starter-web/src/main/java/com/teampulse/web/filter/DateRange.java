package com.teampulse.web.filter;

import com.teampulse.web.error.ApiExceptions.InvalidRequestException;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Inclusive {@code from}/{@code to} date filter shared by every list and trend endpoint. Ranges longer
 * than {@value #MAX_DAYS} days or reversed ranges are rejected with 400 (Backend.md §8.1:
 * "invalid filters → 400, never ignored").
 *
 * @param from first day (inclusive), or {@code null} for unbounded
 * @param to   last day (inclusive), or {@code null} for unbounded
 */
public record DateRange(LocalDate from, LocalDate to) {

    public static final int MAX_DAYS = 366;

    public DateRange {
        if (from != null && to != null) {
            if (to.isBefore(from)) {
                throw new InvalidRequestException("to", "'to' must not be before 'from'");
            }
            if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
                throw new InvalidRequestException("to", "Date range must not exceed " + MAX_DAYS + " days");
            }
        }
    }

    /**
     * A bounded range, defaulting missing ends to {@code defaultDays} before {@code today} / {@code today}.
     * Used by trend endpoints that need both ends.
     */
    public DateRange boundedOrDefault(LocalDate today, int defaultDays) {
        LocalDate effectiveTo = to != null ? to : today;
        LocalDate effectiveFrom = from != null ? from : effectiveTo.minusDays(defaultDays - 1L);
        return new DateRange(effectiveFrom, effectiveTo);
    }

    /** {@code true} if {@code date} lies within the range (unbounded ends always match). */
    public boolean contains(LocalDate date) {
        return (from == null || !date.isBefore(from)) && (to == null || !date.isAfter(to));
    }
}
