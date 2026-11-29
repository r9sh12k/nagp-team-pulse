package com.teampulse.notification.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/** Quiet hours and the reminder timezone/DST matrix (P6.3). */
class TimeRulesTest {

    @ParameterizedTest(name = "{0} quiet in [{1},{2}) -> {3}")
    @CsvSource({
            "23:00, 22:00, 07:00, true",   // window spans midnight
            "06:59, 22:00, 07:00, true",
            "07:00, 22:00, 07:00, false",
            "12:00, 22:00, 07:00, false",
            "13:30, 13:00, 14:00, true",   // same-day window
            "14:00, 13:00, 14:00, false"
    })
    void quietHours(LocalTime local, LocalTime start, LocalTime end, boolean quiet) {
        assertThat(TimeRules.isQuiet(local, start, end)).isEqualTo(quiet);
    }

    @Test
    void emailsInQuietHoursAreDeferredToTheirEnd() {
        ZoneId kolkata = ZoneId.of("Asia/Kolkata");
        Instant lateEvening = Instant.parse("2026-11-25T17:30:00Z"); // 23:00 IST

        Instant allowed = TimeRules.nextAllowed(lateEvening, kolkata, LocalTime.of(22, 0), LocalTime.of(7, 0));

        assertThat(allowed).isEqualTo(Instant.parse("2026-11-26T01:30:00Z")); // 07:00 IST next day
    }

    @Test
    void reminderFiresInTheSlotOfItsLocalTime() {
        ZoneId kolkata = ZoneId.of("Asia/Kolkata"); // UTC+05:30, no DST
        Instant slot = Instant.parse("2026-11-25T02:30:00Z"); // 08:00-08:15 IST

        assertThat(TimeRules.reminderDue(LocalTime.of(8, 0), kolkata, slot)).contains(LocalDate.of(2026, 11, 25));
        assertThat(TimeRules.reminderDue(LocalTime.of(8, 10), kolkata, slot)).isPresent();
        assertThat(TimeRules.reminderDue(LocalTime.of(8, 15), kolkata, slot)).as("next slot").isEmpty();
    }

    @Test
    void reminderInsideTheSkippedDstHourFiresOnceAtTheShiftedTime() {
        ZoneId berlin = ZoneId.of("Europe/Berlin");
        // 2026-03-29 02:00 local does not exist; ZonedDateTime moves 02:30 to 03:30 CEST = 01:30Z.
        Instant slot = Instant.parse("2026-03-29T01:30:00Z");

        assertThat(TimeRules.reminderDue(LocalTime.of(2, 30), berlin, slot)).contains(LocalDate.of(2026, 3, 29));
    }

    @Test
    void reminderMatchesTheLocalDayAcrossTheUtcDateLine() {
        ZoneId auckland = ZoneId.of("Pacific/Auckland");
        Instant slot = Instant.parse("2026-11-25T19:00:00Z"); // 08:00 NZDT on Nov 26

        assertThat(TimeRules.reminderDue(LocalTime.of(8, 0), auckland, slot)).contains(LocalDate.of(2026, 11, 26));
    }
}
