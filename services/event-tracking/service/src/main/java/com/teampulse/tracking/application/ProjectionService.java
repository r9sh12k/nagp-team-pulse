package com.teampulse.tracking.application;

import com.teampulse.events.HabitEvents.ActivityTypeChanged;
import com.teampulse.events.HabitEvents.HabitSnapshot;
import com.teampulse.events.HabitEvents.TeamGoalSnapshot;
import com.teampulse.tracking.application.port.HabitLookup;
import com.teampulse.tracking.domain.ActivityTypeRef;
import com.teampulse.tracking.domain.HabitRef;
import com.teampulse.tracking.domain.TeamGoalRef;
import com.teampulse.tracking.infrastructure.persistence.ActivityTypeRefRepository;
import com.teampulse.tracking.infrastructure.persistence.HabitRefRepository;
import com.teampulse.tracking.infrastructure.persistence.TeamGoalRefRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Maintains the local projections of habits, team goals and the activity catalog (P3.1). Updates are
 * idempotent and version-checked, so duplicates and out-of-order deliveries leave the projection correct.
 */
@Service
@Transactional
public class ProjectionService {

    private static final Logger log = LoggerFactory.getLogger(ProjectionService.class);

    private final HabitRefRepository habits;
    private final TeamGoalRefRepository goals;
    private final ActivityTypeRefRepository types;
    private final HabitLookup habitLookup;

    public ProjectionService(HabitRefRepository habits, TeamGoalRefRepository goals, ActivityTypeRefRepository types,
                             HabitLookup habitLookup) {
        this.habits = habits;
        this.goals = goals;
        this.types = types;
        this.habitLookup = habitLookup;
    }

    public void applyHabit(HabitSnapshot snapshot) {
        habits.findById(snapshot.habitId()).ifPresentOrElse(
                existing -> {
                    if (!existing.apply(snapshot)) {
                        log.debug("Ignoring stale habit snapshot v{}", snapshot.version());
                    }
                },
                () -> habits.save(HabitRef.from(snapshot)));
    }

    public void applyTeamGoal(TeamGoalSnapshot snapshot) {
        goals.findById(snapshot.goalId()).ifPresentOrElse(
                existing -> existing.apply(snapshot),
                () -> goals.save(TeamGoalRef.from(snapshot)));
    }

    public void applyActivityType(ActivityTypeChanged event) {
        types.findByCode(event.code()).ifPresentOrElse(
                existing -> existing.apply(event),
                () -> types.save(ActivityTypeRef.from(event)));
    }

    /**
     * Resolves a habit from the projection, falling back to habit-service on a miss (e.g. an activity
     * logged a few hundred milliseconds after the habit was created). A fetched habit is projected so
     * the next lookup is local.
     */
    public Optional<HabitRef> habit(UUID habitId, UUID orgId) {
        Optional<HabitRef> local = habits.findById(habitId);
        if (local.isPresent()) {
            return local;
        }
        return habitLookup.find(habitId, orgId).map(snapshot -> habits.save(HabitRef.from(snapshot)));
    }
}
