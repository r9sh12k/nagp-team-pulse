package com.teampulse.insight.infrastructure.table;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

/**
 * Rollup granularities of {@code tp-insights} with their period labels: {@code D#2026-11-25},
 * {@code W#2026-W48} (ISO week), {@code M#2026-11}. Distinct-participant counts exist per period, so
 * they are never summed across periods (that would double count people).
 */
public enum Granularity {
    DAY("D"),
    WEEK("W"),
    MONTH("M");

    private final String prefix;

    Granularity(String prefix) {
        this.prefix = prefix;
    }

    public String prefix() {
        return prefix;
    }

    /** Label of the period containing {@code date}. */
    public String label(LocalDate date) {
        return switch (this) {
            case DAY -> date.toString();
            case WEEK -> String.format("%d-W%02d", date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
            case MONTH -> String.format("%d-%02d", date.getYear(), date.getMonthValue());
        };
    }

    /** First day of the period containing {@code date}. */
    /**
     * Whether {@code period} is a label this granularity produces (2026-11-28, 2026-W48, 2026-11). Anything else
     * (a typo, a day label sent with month granularity, week 60) can never match a stored item, so callers reject
     * it as a bad request instead of answering a breakdown of empty cells.
     */
    public boolean isLabel(String period) {
        if (period == null) {
            return false;
        }
        try {
            return switch (this) {
                case DAY -> label(LocalDate.parse(period)).equals(period);
                case WEEK -> {
                    if (!period.matches("\\d{4}-W\\d{2}")) {
                        yield false;
                    }
                    int year = Integer.parseInt(period.substring(0, 4));
                    long week = Long.parseLong(period.substring(6));
                    LocalDate monday = LocalDate.of(year, 6, 1).with(IsoFields.WEEK_OF_WEEK_BASED_YEAR, week)
                            .with(DayOfWeek.MONDAY);
                    yield label(monday).equals(period);
                }
                case MONTH -> label(YearMonth.parse(period).atDay(1)).equals(period);
            };
        } catch (DateTimeException | NumberFormatException ex) {
            return false;
        }
    }

    public LocalDate start(LocalDate date) {
        return switch (this) {
            case DAY -> date;
            case WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTH -> date.withDayOfMonth(1);
        };
    }

    /** Last day of the period containing {@code date}. */
    public LocalDate end(LocalDate date) {
        return switch (this) {
            case DAY -> date;
            case WEEK -> start(date).plusDays(6);
            case MONTH -> date.with(TemporalAdjusters.lastDayOfMonth());
        };
    }

    /** Labels of all periods overlapping {@code [from, to]}, oldest first. */
    public List<String> labelsBetween(LocalDate from, LocalDate to) {
        List<String> labels = new ArrayList<>();
        for (LocalDate cursor = start(from); !cursor.isAfter(to); cursor = end(cursor).plusDays(1)) {
            labels.add(label(cursor));
        }
        return labels;
    }
}
