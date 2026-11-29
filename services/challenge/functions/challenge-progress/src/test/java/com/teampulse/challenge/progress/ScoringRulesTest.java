package com.teampulse.challenge.progress;

import com.teampulse.challenge.progress.ScoringRules.ChallengeRules;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Scoring tables for each metric, daily cap and window boundaries (P4.3). */
class ScoringRulesTest {

    private static final LocalDate START = LocalDate.of(2026, 12, 1);
    private static final LocalDate END = LocalDate.of(2026, 12, 28);
    private static final ChallengeRules RULES = new ChallengeRules("ACTIVE", START, END, "SUM_QUANTITY",
            new BigDecimal("20000"), new BigDecimal("200000"), List.of("STEPS"));

    @ParameterizedTest(name = "{0} quantity={1} alreadyToday={2} -> {3}")
    @CsvSource({
            "SUM_QUANTITY, 8200, 0, 8200",
            "COUNT_EVENTS, 8200, 0, 1",
            "ACTIVE_DAYS, 8200, 0, 1",
            "ACTIVE_DAYS, 500, 1, 0"     // second activity on the same day adds no active day
    })
    void rawPointsPerMetric(String metric, String quantity, String already, String expected) {
        assertThat(ScoringRules.rawPoints(metric, new BigDecimal(quantity), new BigDecimal(already)))
                .isEqualByComparingTo(expected);
    }

    @ParameterizedTest(name = "raw={0} alreadyToday={1} cap={2} -> {3}")
    @CsvSource({
            "8000, 0, 20000, 8000",
            "8000, 15000, 20000, 5000",
            "8000, 20000, 20000, 0",
            "8000, 25000, 20000, 0"
    })
    void dailyCapLimitsPoints(String raw, String already, String cap, String expected) {
        assertThat(ScoringRules.applyDailyCap(new BigDecimal(raw), new BigDecimal(already), new BigDecimal(cap)))
                .isEqualByComparingTo(expected);
    }

    @Test
    void noCapMeansUnlimited() {
        assertThat(ScoringRules.applyDailyCap(new BigDecimal("99999"), new BigDecimal("50000"), null))
                .isEqualByComparingTo("99999");
    }

    @Test
    void countsOnlyQualifyingTypesInsideTheWindowOfAnOpenChallenge() {
        assertThat(ScoringRules.counts(RULES, "STEPS", START)).as("first day").isTrue();
        assertThat(ScoringRules.counts(RULES, "STEPS", END)).as("last day").isTrue();
        assertThat(ScoringRules.counts(RULES, "STEPS", START.minusDays(1))).isFalse();
        assertThat(ScoringRules.counts(RULES, "STEPS", END.plusDays(1))).isFalse();
        assertThat(ScoringRules.counts(RULES, "WATER", START)).isFalse();

        ChallengeRules cancelled = new ChallengeRules("CANCELLED", START, END, "SUM_QUANTITY", null, null, List.of("STEPS"));
        assertThat(ScoringRules.counts(cancelled, "STEPS", START)).isFalse();
    }

    @Test
    void progressPercentIsCappedAndOptional() {
        assertThat(ScoringRules.progressPercent(new BigDecimal("100000"), new BigDecimal("200000"))).isEqualTo(50);
        assertThat(ScoringRules.progressPercent(new BigDecimal("300000"), new BigDecimal("200000"))).isEqualTo(100);
        assertThat(ScoringRules.progressPercent(new BigDecimal("300000"), null)).isNull();
    }
}
