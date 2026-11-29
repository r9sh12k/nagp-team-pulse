package com.teampulse.habit.application;

import com.teampulse.events.IdentityEvents.ErasureCompleted;
import com.teampulse.habit.infrastructure.persistence.HabitRepository;
import com.teampulse.habit.infrastructure.persistence.TeamGoalParticipantRepository;
import com.teampulse.messaging.outbox.OutboxWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** habit-service's step of the erasure saga (ADR-030): delete a leaver's habits and participations. */
@Service
public class HabitErasureService {

    static final String SERVICE_NAME = "habit-service";
    private static final Logger log = LoggerFactory.getLogger(HabitErasureService.class);

    private final HabitRepository habits;
    private final TeamGoalParticipantRepository participants;
    private final OutboxWriter outbox;

    public HabitErasureService(HabitRepository habits, TeamGoalParticipantRepository participants,
                               OutboxWriter outbox) {
        this.habits = habits;
        this.participants = participants;
        this.outbox = outbox;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void erase(UUID employeeId) {
        int deletedHabits = habits.deleteByOwner(employeeId);
        int deletedParticipations = participants.deleteByEmployee(employeeId);
        outbox.append(new ErasureCompleted(employeeId, SERVICE_NAME));
        log.info("Erased {} habits and {} participations of an offboarded employee", deletedHabits, deletedParticipations);
    }
}
