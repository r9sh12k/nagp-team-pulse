package com.teampulse.tracking.application;

import com.teampulse.events.IdentityEvents.ErasureCompleted;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.tracking.infrastructure.persistence.ActivityEventRepository;
import com.teampulse.tracking.infrastructure.persistence.HabitRefRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * event-tracking-service's erasure step (ADR-030). Deleting raw activities here also guarantees that
 * full rebuilds (which re-emit from {@code tracking_db}) can never resurrect erased data.
 */
@Service
public class TrackingErasureService {

    static final String SERVICE_NAME = "event-tracking-service";
    private static final Logger log = LoggerFactory.getLogger(TrackingErasureService.class);

    private final ActivityEventRepository activities;
    private final HabitRefRepository habits;
    private final OutboxWriter outbox;

    public TrackingErasureService(ActivityEventRepository activities, HabitRefRepository habits, OutboxWriter outbox) {
        this.activities = activities;
        this.habits = habits;
        this.outbox = outbox;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void erase(UUID employeeId) {
        int deleted = activities.deleteByEmployee(employeeId);
        habits.deleteByOwner(employeeId);
        outbox.append(new ErasureCompleted(employeeId, SERVICE_NAME));
        log.info("Erased {} activities of an offboarded employee", deleted);
    }
}
