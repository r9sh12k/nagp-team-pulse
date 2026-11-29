package com.teampulse.tracking.streak;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Pure streak computation (P3.4). The streak is <em>recomputed</em> from day totals rather than
 * incremented, which makes it robust to duplicate, out-of-order and retracted activities.
 *
 * <p>Rules:
 * <ul>
 *   <li>A period (day, or ISO week Monday-Sunday) is <em>met</em> when its total reaches its target.</li>
 *   <li>The current streak counts consecutive met periods ending at the current period; an unmet
 *       current period does not break the streak yet ("a streak survives until a full period is missed").</li>
 *   <li>Each day keeps the target that applied when it was logged, so later target edits do not
 *       rewrite history.</li>
 * </ul>
 */
public final class StreakCalculator {

    /** Milestones that trigger {@code StreakMilestoneReached}. */
    public static final List<Integer> MILESTONES = List.of(3, 7, 14, 30, 60, 100);

    private StreakCalculator() {
    }

    /** Habit period. */
    public enum Period { DAILY, WEEKLY }

    /** Total logged on one local day, with the target snapshot of that day. */
    public record DayTotal(LocalDate date, BigDecimal sum, BigDecimal target) {
    }

    /**
     * Streak state.
     *
     * @param lastMetPeriod {@code yyyy-MM-dd} or {@code yyyy-Www} of the most recent met period, or {@code null}
     */
    public record StreakState(int current, int longest, String lastMetPeriod) {
        public static final StreakState EMPTY = new StreakState(0, 0, null);
    }

    /**
     * Computes the streak as of {@code today} (the employee's local date).
     *
     * @param days         day totals in any order; days after {@code today} are ignored
     * @param period       daily or weekly target
     * @param weeklyTarget target for weekly habits (daily habits use each day's own target)
     */
    public static StreakState compute(List<DayTotal> days, Period period, BigDecimal weeklyTarget, LocalDate today) {
        TreeSet<LocalDate> met = metPeriodStarts(days, period, weeklyTarget, today);
        if (met.isEmpty()) {
            return StreakState.EMPTY;
        }
        LocalDate current = periodStart(today, period);
        LocalDate cursor = met.contains(current) ? current : previous(current, period);
        int currentStreak = 0;
        while (met.contains(cursor)) {
            currentStreak++;
            cursor = previous(cursor, period);
        }
        return new StreakState(currentStreak, Math.max(longestRun(met, period), currentStreak), label(met.last(), period));
    }

    /** Milestones crossed when a streak moves from {@code before} to {@code after}. */
    public static List<Integer> milestonesCrossed(int before, int after) {
        return MILESTONES.stream().filter(m -> before < m && after >= m).toList();
    }

    private static TreeSet<LocalDate> metPeriodStarts(List<DayTotal> days, Period period, BigDecimal weeklyTarget,
                                                      LocalDate today) {
        TreeSet<LocalDate> met = new TreeSet<>();
        if (period == Period.DAILY) {
            for (DayTotal day : days) {
                if (!day.date().isAfter(today) && isMet(day.sum(), day.target())) {
                    met.add(day.date());
                }
            }
            return met;
        }
        Map<LocalDate, BigDecimal> weekSums = new TreeMap<>();
        for (DayTotal day : days) {
            if (!day.date().isAfter(today)) {
                weekSums.merge(periodStart(day.date(), Period.WEEKLY), nonNull(day.sum()), BigDecimal::add);
            }
        }
        weekSums.forEach((weekStart, sum) -> {
            if (isMet(sum, weeklyTarget)) {
                met.add(weekStart);
            }
        });
        return met;
    }

    private static int longestRun(TreeSet<LocalDate> met, Period period) {
        int longest = 0;
        int run = 0;
        LocalDate previous = null;
        for (LocalDate start : met) {
            run = previous != null && previous(start, period).equals(previous) ? run + 1 : 1;
            longest = Math.max(longest, run);
            previous = start;
        }
        return longest;
    }

    private static boolean isMet(BigDecimal sum, BigDecimal target) {
        return target != null && target.signum() > 0 && nonNull(sum).compareTo(target) >= 0;
    }

    static LocalDate periodStart(LocalDate date, Period period) {
        return period == Period.DAILY ? date : date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private static LocalDate previous(LocalDate periodStart, Period period) {
        return period == Period.DAILY ? periodStart.minusDays(1) : periodStart.minusWeeks(1);
    }

    static String label(LocalDate periodStart, Period period) {
        if (period == Period.DAILY) {
            return periodStart.toString();
        }
        return String.format("%d-W%02d", periodStart.get(IsoFields.WEEK_BASED_YEAR),
                periodStart.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }

    private static BigDecimal nonNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
