package com.teampulse.challenge.infrastructure.messaging;

import com.teampulse.challenge.application.ChallengeErasureService;
import com.teampulse.challenge.application.CloseOutService;
import com.teampulse.challenge.infrastructure.persistence.ActivityTypeCatalog;
import com.teampulse.challenge.infrastructure.persistence.ChallengeRepository;
import com.teampulse.events.EventTypes;
import com.teampulse.events.HabitEvents.ActivityTypeChanged;
import com.teampulse.events.IdentityEvents.EmployeeOffboarded;
import com.teampulse.events.IdentityEvents.OrgNodeMoved;
import com.teampulse.events.SchedulerTick;
import com.teampulse.messaging.consume.EventHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Consumers of the {@code challenge-service} queue (routing.yaml) besides the platform node handlers. */
@Configuration(proxyBeanMethods = false)
public class ChallengeEventHandlers {

    @Bean
    EventHandler<ActivityTypeChanged> catalogProjection(ActivityTypeCatalog catalog) {
        return EventHandler.of("catalog", EventTypes.ACTIVITY_TYPE_CHANGED, ActivityTypeChanged.class,
                e -> catalog.upsert(e.orgId(), e.data().code(), e.data().sensitive(), e.data().active()));
    }

    @Bean
    EventHandler<OrgNodeMoved> rebaseChallengeScopes(ChallengeRepository challenges) {
        return EventHandler.of("rebaseScopes", EventTypes.ORG_NODE_MOVED, OrgNodeMoved.class,
                e -> challenges.rebaseScopePaths(e.data().oldPath(), e.data().newPath()));
    }

    /** Hourly EventBridge Scheduler tick (ADR-021); runs in the system context and fans out per tenant. */
    @Bean
    EventHandler<SchedulerTick> closeOutTick(CloseOutService closeOut) {
        return EventHandler.of("closeOut", EventTypes.CHALLENGE_CLOSE_OUT_TICK, SchedulerTick.class,
                e -> closeOut.onTick());
    }

    @Bean
    EventHandler<EmployeeOffboarded> erasure(ChallengeErasureService erasure) {
        return EventHandler.of("erasure", EventTypes.EMPLOYEE_OFFBOARDED, EmployeeOffboarded.class,
                e -> erasure.erase(e.data().employeeId()));
    }
}
