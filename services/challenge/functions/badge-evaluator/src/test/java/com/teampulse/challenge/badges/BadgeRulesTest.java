package com.teampulse.challenge.badges;

import com.teampulse.events.ChallengeEvents.BadgeRule;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Rule-evaluation tables for every rule type (P4.5). */
class BadgeRulesTest {

    private static final List<BadgeRule> RULES = List.of(
            new BadgeRule("WEEK_WARRIOR", "Week Warrior", "STREAK_REACHED", new BigDecimal("7"), null),
            new BadgeRule("MONTH_MASTER", "Month Master", "STREAK_REACHED", new BigDecimal("30"), null),
            new BadgeRule("FIRST_STEP", "First step", "FIRST_ACTIVITY", null, null),
            new BadgeRule("FIRST_SPLASH", "First splash", "FIRST_ACTIVITY", null, "WATER"),
            new BadgeRule("MILLIONAIRE", "Million steps", "TOTAL_QUANTITY", new BigDecimal("1000000"), "STEPS"),
            new BadgeRule("FINISHER", "Finisher", "CHALLENGE_COMPLETED", null, null),
            new BadgeRule("PODIUM", "Podium", "TEAM_PODIUM", null, null));

    @Test
    void aSevenDayStreakAwardsWeekWarrior() {
        assertThat(BadgeRules.forStreak(RULES, 6)).isEmpty();
        assertThat(BadgeRules.forStreak(RULES, 7)).extracting(BadgeRule::badgeCode).containsExactly("WEEK_WARRIOR");
        assertThat(BadgeRules.forStreak(RULES, 31)).extracting(BadgeRule::badgeCode)
                .containsExactly("WEEK_WARRIOR", "MONTH_MASTER");
    }

    @Test
    void firstActivityRulesMatchAnyOrTheirType() {
        assertThat(BadgeRules.forFirstActivity(RULES, "STEPS")).extracting(BadgeRule::badgeCode).containsExactly("FIRST_STEP");
        assertThat(BadgeRules.forFirstActivity(RULES, "WATER")).extracting(BadgeRule::badgeCode)
                .containsExactly("FIRST_STEP", "FIRST_SPLASH");
    }

    @Test
    void totalQuantityRulesUseTheRunningTotalOfTheirType() {
        assertThat(BadgeRules.forTotal(RULES, "STEPS", new BigDecimal("999999"))).isEmpty();
        assertThat(BadgeRules.forTotal(RULES, "STEPS", new BigDecimal("1000000"))).hasSize(1);
        assertThat(BadgeRules.forTotal(RULES, "WATER", new BigDecimal("5000000"))).isEmpty();
    }

    @Test
    void challengeAndPodiumRules() {
        assertThat(BadgeRules.forChallengeProgress(RULES, 99)).isEmpty();
        assertThat(BadgeRules.forChallengeProgress(RULES, null)).isEmpty();
        assertThat(BadgeRules.forChallengeProgress(RULES, 100)).extracting(BadgeRule::badgeCode).containsExactly("FINISHER");
        assertThat(BadgeRules.forPodium(RULES)).extracting(BadgeRule::badgeCode).containsExactly("PODIUM");
    }
}
