package com.teampulse.notification.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * Time rules of notifications, pure so the timezone/DST matrix can be unit-tested (P6.3):
 * quiet hours (possibly spanning midnight) and 15-minute reminder slots.
 */
public final class TimeRules {

    /** Scheduler tick period (ADR-021). */
    public static final Duration SLOT = Duration.ofMinutes(15);

    private TimeRules() {
    }

    /**
     * {@code true} if {@code local} falls in the quiet window {@code [start, end)}. A window whose start is
     * after its end spans midnight (e.g. 22:00-07:00). {@code null} bounds mean no quiet hours.
     */
    public static boolean isQuiet(LocalTime local, LocalTime start, LocalTime end) {
        if (start == null || end == null || start.equals(end)) {
            return false;
        }
        return start.isBefore(end)
                ? !local.isBefore(start) && local.isBefore(end)
                : !local.isBefore(start) || local.isBefore(end);
    }

    /** First instant at or after {@code now} outside the quiet window, in the recipient's zone. */
    public static Instant nextAllowed(Instant now, ZoneId zone, LocalTime start, LocalTime end) {
        ZonedDateTime local = now.atZone(zone);
        if (!isQuiet(local.toLocalTime(), start, end)) {
            return now;
        }
        ZonedDateTime endToday = local.with(end);
        return (endToday.isAfter(local) ? endToday : endToday.plusDays(1)).toInstant();
    }

    /**
     * If a daily reminder at {@code reminderTime} (recipient-local) falls inside the slot
     * {@code [slotStart, slotStart + 15 min)}, returns the local date it belongs to.
     *
     * <p>Uses real instants, so DST transitions are handled by {@link ZonedDateTime}: a reminder in a
     * skipped hour fires once at the shifted time, a reminder in a repeated hour fires once (first
     * occurrence) because the slot is matched on instants.
     */
    public static Optional<LocalDate> reminderDue(LocalTime reminderTime, ZoneId zone, Instant slotStart) {
        Instant slotEnd = slotStart.plus(SLOT);
        LocalDate localDay = slotStart.atZone(zone).toLocalDate();
        for (LocalDate day : new LocalDate[]{localDay.minusDays(1), localDay, localDay.plusDays(1)}) {
            Instant fireAt = ZonedDateTime.of(day, reminderTime, zone).toInstant();
            if (!fireAt.isBefore(slotStart) && fireAt.isBefore(slotEnd)) {
                return Optional.of(day);
            }
        }
        return Optional.empty();
    }
}
