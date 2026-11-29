package com.teampulse.habit.domain;

import com.teampulse.web.error.ApiExceptions.ConflictException;
import com.teampulse.web.error.ApiExceptions.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Catalog bounds, habit lifecycle and the "no sensitive team goals" rule (P2.1-P2.3). */
class HabitDomainTest {

    private final ActivityType steps = new ActivityType("STEPS", "Steps", "STEPS",
            new BigDecimal("50000"), new BigDecimal("100000"), false);
    private final ActivityType sleep = new ActivityType("SLEEP", "Sleep", "MINUTES",
            new BigDecimal("960"), new BigDecimal("1440"), true);

    @Test
    void habitTakesItsUnitFromTheCatalog() {
        Habit habit = habit(new BigDecimal("8000"));

        assertThat(habit.getUnit()).isEqualTo("STEPS");
        assertThat(habit.getScheduleDays()).containsExactly(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
        assertThat(habit.getStatus()).isEqualTo(HabitStatus.ACTIVE);
    }

    @Test
    void rejectsImplausibleTargets() {
        assertThatThrownBy(() -> habit(new BigDecimal("100001"))).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> habit(BigDecimal.ZERO)).isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void weeklyTargetsMayBeSevenTimesTheDailyBound() {
        Habit weekly = new Habit(UUID.randomUUID(), "Weekly", steps, new BigDecimal("700000"), HabitPeriod.WEEKLY,
                null, null, "UTC");
        assertThat(weekly.getPeriod()).isEqualTo(HabitPeriod.WEEKLY);
    }

    @Test
    void lifecyclePauseResumeArchive() {
        Habit habit = habit(new BigDecimal("8000"));

        habit.pause();
        assertThatThrownBy(habit::pause).isInstanceOf(ConflictException.class);
        habit.resume();
        habit.archive();

        assertThat(habit.getStatus()).isEqualTo(HabitStatus.ARCHIVED);
        assertThatThrownBy(habit::archive).isInstanceOf(ConflictException.class);
    }

    @Test
    void teamGoalsCannotUseSensitiveActivityTypes() {
        assertThatThrownBy(() -> new TeamGoal(UUID.randomUUID(), "/o/b/a/p", "Sleep more", sleep,
                new BigDecimal("420"), HabitPeriod.DAILY, LocalDate.of(2026, 12, 1), null, UUID.randomUUID()))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("sensitive");
    }

    @Test
    void catalogRejectsInconsistentBounds() {
        assertThatThrownBy(() -> new ActivityType("WATER", "Water", "ML", new BigDecimal("2000"),
                new BigDecimal("1000"), false)).isInstanceOf(InvalidRequestException.class);
    }

    private Habit habit(BigDecimal target) {
        return new Habit(UUID.randomUUID(), "Walk", steps, target, HabitPeriod.DAILY,
                Set.of(DayOfWeek.FRIDAY, DayOfWeek.MONDAY), null, "Asia/Kolkata");
    }
}
