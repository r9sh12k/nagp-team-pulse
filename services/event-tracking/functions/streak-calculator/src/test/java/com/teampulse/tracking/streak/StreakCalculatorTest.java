package com.teampulse.tracking.streak;

import com.teampulse.tracking.streak.StreakCalculator.DayTotal;
import com.teampulse.tracking.streak.StreakCalculator.Period;
import com.teampulse.tracking.streak.StreakCalculator.StreakState;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Table-driven streak cases of P3.4: gaps, duplicates, out-of-order, retraction, weekly targets. */
class StreakCalculatorTest {

    private static final BigDecimal TARGET = new BigDecimal("8000");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 25); // a Wednesday

    @Test
    void countsConsecutiveMetDaysEndingToday() {
        StreakState s = daily(met(TODAY), met(TODAY.minusDays(1)), met(TODAY.minusDays(2)));

        assertThat(s.current()).isEqualTo(3);
        assertThat(s.longest()).isEqualTo(3);
        assertThat(s.lastMetPeriod()).isEqualTo("2026-11-25");
    }

    @Test
    void todayNotYetMetDoesNotBreakTheStreak() {
        StreakState s = daily(day(TODAY, "100"), met(TODAY.minusDays(1)), met(TODAY.minusDays(2)));

        assertThat(s.current()).isEqualTo(2);
    }

    @Test
    void aMissedFullDayResetsTheCurrentStreakButKeepsTheLongest() {
        StreakState s = daily(met(TODAY), met(TODAY.minusDays(2)), met(TODAY.minusDays(3)), met(TODAY.minusDays(4)));

        assertThat(s.current()).isEqualTo(1);
        assertThat(s.longest()).isEqualTo(3);
    }

    @Test
    void orderOfInputDoesNotMatter() {
        List<DayTotal> days = new ArrayList<>(List.of(met(TODAY.minusDays(2)), met(TODAY), met(TODAY.minusDays(1))));
        assertThat(StreakCalculator.compute(days, Period.DAILY, null, TODAY).current()).isEqualTo(3);
    }

    @Test
    void retractionThatDropsADayBelowTargetBreaksTheStreak() {
        // After an ActivityRetracted the day sum is lower: yesterday is no longer met.
        StreakState s = daily(met(TODAY), day(TODAY.minusDays(1), "7999"), met(TODAY.minusDays(2)));

        assertThat(s.current()).isEqualTo(1);
    }

    @Test
    void eachDayIsJudgedAgainstItsOwnTargetSnapshot() {
        DayTotal oldTargetMet = new DayTotal(TODAY.minusDays(1), new BigDecimal("5000"), new BigDecimal("5000"));
        StreakState s = daily(met(TODAY), oldTargetMet);

        assertThat(s.current()).isEqualTo(2);
    }

    @Test
    void futureDaysAreIgnored() {
        StreakState s = daily(met(TODAY.plusDays(1)));
        assertThat(s.current()).isZero();
    }

    @Test
    void weeklyStreaksSumDaysPerIsoWeek() {
        LocalDate thisMonday = LocalDate.of(2026, 11, 23);
        List<DayTotal> days = List.of(
                day(thisMonday.minusWeeks(1), "20000"), day(thisMonday.minusWeeks(1).plusDays(3), "20000"),
                day(thisMonday.minusWeeks(2).plusDays(6), "40000"),
                day(thisMonday, "1000")); // current week in progress, not yet met

        StreakState s = StreakCalculator.compute(days, Period.WEEKLY, new BigDecimal("35000"), TODAY);

        assertThat(s.current()).isEqualTo(2);
        assertThat(s.lastMetPeriod()).isEqualTo("2026-W47");
    }

    @Test
    void reportsMilestonesCrossed() {
        assertThat(StreakCalculator.milestonesCrossed(6, 7)).containsExactly(7);
        assertThat(StreakCalculator.milestonesCrossed(2, 14)).containsExactly(3, 7, 14);
        assertThat(StreakCalculator.milestonesCrossed(7, 7)).isEmpty();
    }

    private static StreakState daily(DayTotal... days) {
        return StreakCalculator.compute(List.of(days), Period.DAILY, null, TODAY);
    }

    private static DayTotal met(LocalDate date) {
        return new DayTotal(date, TARGET, TARGET);
    }

    private static DayTotal day(LocalDate date, String sum) {
        return new DayTotal(date, new BigDecimal(sum), TARGET);
    }
}
