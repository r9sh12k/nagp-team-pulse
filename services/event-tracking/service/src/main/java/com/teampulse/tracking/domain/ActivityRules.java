package com.teampulse.tracking.domain;

import com.teampulse.web.error.ApiExceptions.InvalidRequestException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Plausibility rules for a new activity (P3.2), kept pure so they are exhaustively unit-tested:
 * positive quantity within the per-event bound, the daily bound including what was already logged,
 * not in the future (small clock-skew allowance) and at most 7 days old (anti-gaming, Backend.md §16).
 */
public final class ActivityRules {

    public static final Duration MAX_BACKFILL = Duration.ofDays(7);
    public static final Duration CLOCK_SKEW = Duration.ofMinutes(5);

    private ActivityRules() {
    }

    public static void validateQuantity(BigDecimal quantity, BigDecimal maxPerEvent, BigDecimal alreadyToday,
                                        BigDecimal maxPerDay) {
        if (quantity == null || quantity.signum() <= 0) {
            throw new InvalidRequestException("quantity", "quantity must be positive");
        }
        if (quantity.compareTo(maxPerEvent) > 0) {
            throw new InvalidRequestException("quantity", "quantity exceeds the per-activity maximum of " + maxPerEvent);
        }
        if (alreadyToday.add(quantity).compareTo(maxPerDay) > 0) {
            throw new InvalidRequestException("quantity", "the daily maximum of " + maxPerDay + " would be exceeded");
        }
    }

    public static void validateOccurredAt(Instant occurredAt, Instant now) {
        if (occurredAt == null) {
            throw new InvalidRequestException("occurredAt", "occurredAt is required");
        }
        if (occurredAt.isAfter(now.plus(CLOCK_SKEW))) {
            throw new InvalidRequestException("occurredAt", "occurredAt must not be in the future");
        }
        if (occurredAt.isBefore(now.minus(MAX_BACKFILL))) {
            throw new InvalidRequestException("occurredAt", "activities older than 7 days cannot be logged");
        }
    }

    /** The employee-local calendar day the activity belongs to. */
    public static LocalDate localDate(Instant occurredAt, ZoneId zone) {
        return occurredAt.atZone(zone).toLocalDate();
    }
}
