package com.teampulse.challenge.badges;

import com.teampulse.events.ChallengeEvents.BadgeRule;

import java.math.BigDecimal;
import java.util.List;

/**
 * Pure badge-rule evaluation (P4.5). Each method answers "which rules of the snapshot does this fact
 * satisfy?"; awarding exactly once is the table's job (conditional put).
 */
public final class BadgeRules {

    private BadgeRules() {
    }

    /** STREAK_REACHED rules whose threshold the streak reached. */
    public static List<BadgeRule> forStreak(List<BadgeRule> rules, int currentStreak) {
        return rules.stream()
                .filter(r -> "STREAK_REACHED".equals(r.ruleType()))
                .filter(r -> r.threshold() != null && BigDecimal.valueOf(currentStreak).compareTo(r.threshold()) >= 0)
                .toList();
    }

    /** FIRST_ACTIVITY rules matching the activity type (or any type when the rule has none). */
    public static List<BadgeRule> forFirstActivity(List<BadgeRule> rules, String activityType) {
        return rules.stream()
                .filter(r -> "FIRST_ACTIVITY".equals(r.ruleType()))
                .filter(r -> r.activityType() == null || r.activityType().equals(activityType))
                .toList();
    }

    /** TOTAL_QUANTITY rules for the type whose threshold the running total reached. */
    public static List<BadgeRule> forTotal(List<BadgeRule> rules, String activityType, BigDecimal runningTotal) {
        return rules.stream()
                .filter(r -> "TOTAL_QUANTITY".equals(r.ruleType()))
                .filter(r -> r.activityType() == null || r.activityType().equals(activityType))
                .filter(r -> r.threshold() != null && runningTotal.compareTo(r.threshold()) >= 0)
                .toList();
    }

    /** CHALLENGE_COMPLETED rules once the individual goal is fully reached. */
    public static List<BadgeRule> forChallengeProgress(List<BadgeRule> rules, Integer progressPercent) {
        if (progressPercent == null || progressPercent < 100) {
            return List.of();
        }
        return ofType(rules, "CHALLENGE_COMPLETED");
    }

    /** TEAM_PODIUM rules for members of a podium team at close-out. */
    public static List<BadgeRule> forPodium(List<BadgeRule> rules) {
        return ofType(rules, "TEAM_PODIUM");
    }

    private static List<BadgeRule> ofType(List<BadgeRule> rules, String type) {
        return rules.stream().filter(r -> type.equals(r.ruleType())).toList();
    }
}
