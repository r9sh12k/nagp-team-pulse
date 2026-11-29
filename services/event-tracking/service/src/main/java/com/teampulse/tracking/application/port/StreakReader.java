package com.teampulse.tracking.application.port;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Port to {@code tp-streaks}, written by the streak-calculator Lambda of the same bounded context
 * (ADR-014) and read here for the progress and streak endpoints.
 */
public interface StreakReader {

    /** Streaks of all of the employee's habits. */
    List<StreakView> streaks(UUID employeeId);

    /** Day totals for the requested (habit, day) pairs; missing days are absent from the map. */
    Map<HabitDay, BigDecimal> dayTotals(UUID employeeId, List<HabitDay> keys);

    /** A (habit, local day) key. */
    record HabitDay(UUID habitId, LocalDate day) {
    }

    /** Streak of one habit as stored by streak-calculator. */
    record StreakView(UUID habitId, int current, int longest, String period, String lastMetPeriod) {
    }
}
