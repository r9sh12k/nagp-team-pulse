package com.teampulse.tracking.application;

import com.teampulse.security.CurrentUser;
import com.teampulse.security.TeamPulsePrincipal;
import com.teampulse.tracking.application.port.StreakReader;
import com.teampulse.tracking.application.port.StreakReader.HabitDay;
import com.teampulse.tracking.application.port.StreakReader.StreakView;
import com.teampulse.tracking.domain.HabitRef;
import com.teampulse.tracking.infrastructure.persistence.HabitRefRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Personal progress for the SPA's progress rings/cards and the streak list (P3.5). Owner-only: the
 * employee always comes from the token (rule P1).
 */
@Service
@Transactional(readOnly = true)
public class ProgressService {

    private final HabitRefRepository habits;
    private final StreakReader streaks;

    public ProgressService(HabitRefRepository habits, StreakReader streaks) {
        this.habits = habits;
        this.streaks = streaks;
    }

    public List<StreakView> myStreaks() {
        return streaks.streaks(CurrentUser.require().employeeId());
    }

    /**
     * Progress of every active habit on {@code date} (default: today in the employee's zone). Daily habits
     * report the day total; weekly habits the Monday-to-date total.
     */
    public List<HabitProgress> myProgress(LocalDate date) {
        TeamPulsePrincipal me = CurrentUser.require();
        LocalDate day = date != null ? date : LocalDate.now(me.timezone());
        List<HabitRef> active = habits.findActiveByOwner(me.employeeId());

        List<HabitDay> keys = new ArrayList<>();
        for (HabitRef habit : active) {
            daysCounted(habit, day).forEach(d -> keys.add(new HabitDay(habit.getId(), d)));
        }
        Map<HabitDay, BigDecimal> totals = keys.isEmpty() ? Map.of() : streaks.dayTotals(me.employeeId(), keys);

        return active.stream().map(habit -> {
            BigDecimal sum = daysCounted(habit, day).stream()
                    .map(d -> totals.getOrDefault(new HabitDay(habit.getId(), d), BigDecimal.ZERO))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return HabitProgress.of(habit, sum);
        }).toList();
    }

    private static List<LocalDate> daysCounted(HabitRef habit, LocalDate day) {
        if (!"WEEKLY".equals(habit.getPeriod())) {
            return List.of(day);
        }
        LocalDate monday = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return monday.datesUntil(day.plusDays(1)).toList();
    }

    /**
     * Progress of one habit.
     *
     * @param percent 0-100 (capped), rounded down
     */
    public record HabitProgress(UUID habitId, String activityType, String unit, String period, BigDecimal target,
                                BigDecimal total, int percent, boolean met) {
        static HabitProgress of(HabitRef habit, BigDecimal total) {
            BigDecimal target = habit.getTargetValue();
            int percent = target.signum() == 0 ? 0 : total.multiply(BigDecimal.valueOf(100))
                    .divide(target, 0, RoundingMode.DOWN).min(BigDecimal.valueOf(100)).intValue();
            return new HabitProgress(habit.getId(), habit.getActivityType(), habit.getUnit(), habit.getPeriod(),
                    target, total, percent, total.compareTo(target) >= 0);
        }
    }
}
