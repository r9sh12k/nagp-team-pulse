package com.teampulse.challenge.progress;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/**
 * Pure scoring rules of challenge-progress (P4.3, ADR-020). Kept free of AWS types so every metric,
 * cap and window boundary is covered by table-driven unit tests.
 */
public final class ScoringRules {

    private ScoringRules() {
    }

    /** The parts of a challenge projection that scoring needs. */
    public record ChallengeRules(String status, LocalDate startDate, LocalDate endDate, String metric,
                                 BigDecimal dailyCap, BigDecimal goalValue, List<String> activityTypes) {
    }

    /**
     * {@code true} if an activity of {@code type} on the participant's local {@code day} counts: the challenge
     * is published/active, the day lies inside the window (inclusive) and the type is part of the challenge.
     * Sensitive activities never reach this point (filtered first, rule P4).
     */
    public static boolean counts(ChallengeRules rules, String type, LocalDate day) {
        boolean open = "PUBLISHED".equals(rules.status()) || "ACTIVE".equals(rules.status());
        return open && !day.isBefore(rules.startDate()) && !day.isAfter(rules.endDate())
                && rules.activityTypes().contains(type);
    }

    /**
     * Raw points of one activity.
     *
     * @param pointsAlreadyToday the participant's points in this challenge on that day before this activity
     */
    public static BigDecimal rawPoints(String metric, BigDecimal quantity, BigDecimal pointsAlreadyToday) {
        return switch (metric) {
            case "SUM_QUANTITY" -> quantity;
            case "COUNT_EVENTS" -> BigDecimal.ONE;
            case "ACTIVE_DAYS" -> pointsAlreadyToday.signum() == 0 ? BigDecimal.ONE : BigDecimal.ZERO;
            default -> throw new IllegalArgumentException("Unknown metric " + metric);
        };
    }

    /** Points allowed after the per-participant daily cap ({@code null} cap = unlimited). */
    public static BigDecimal applyDailyCap(BigDecimal raw, BigDecimal pointsAlreadyToday, BigDecimal dailyCap) {
        if (dailyCap == null) {
            return raw;
        }
        BigDecimal remaining = dailyCap.subtract(pointsAlreadyToday).max(BigDecimal.ZERO);
        return raw.min(remaining);
    }

    /** Progress towards the individual goal, 0-100, or {@code null} without a goal. */
    public static Integer progressPercent(BigDecimal points, BigDecimal goalValue) {
        if (goalValue == null || goalValue.signum() <= 0) {
            return null;
        }
        return points.multiply(BigDecimal.valueOf(100)).divide(goalValue, 0, RoundingMode.DOWN)
                .max(BigDecimal.ZERO).min(BigDecimal.valueOf(100)).intValue();
    }
}
