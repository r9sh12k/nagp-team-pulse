package com.teampulse.challenge.domain;

/** Badge rule types evaluated by badge-evaluator (P4.5). */
public enum BadgeRuleType {
    /** Streak length ≥ threshold (e.g. 7 → "Week Warrior"). */
    STREAK_REACHED(true),
    /** First activity (optionally of one type). */
    FIRST_ACTIVITY(false),
    /** Lifetime quantity of a type ≥ threshold. */
    TOTAL_QUANTITY(true),
    /** Reached 100 % of a challenge goal. */
    CHALLENGE_COMPLETED(false),
    /** Member of a top-3 team when a challenge closes. */
    TEAM_PODIUM(false);

    private final boolean needsThreshold;

    BadgeRuleType(boolean needsThreshold) {
        this.needsThreshold = needsThreshold;
    }

    public boolean needsThreshold() {
        return needsThreshold;
    }
}
