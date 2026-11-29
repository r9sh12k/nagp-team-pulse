package com.teampulse.habit.infrastructure.messaging;

import com.teampulse.events.EventTypes;
import com.teampulse.events.IdentityEvents.EmployeeOffboarded;
import com.teampulse.events.IdentityEvents.OrgNodeArchived;
import com.teampulse.events.IdentityEvents.OrgNodeCreated;
import com.teampulse.events.IdentityEvents.OrgNodeMoved;
import com.teampulse.habit.application.ActivityTypeService;
import com.teampulse.habit.application.HabitErasureService;
import com.teampulse.habit.application.TeamGoalService;
import com.teampulse.habit.infrastructure.persistence.TeamGoalRepository;
import com.teampulse.messaging.consume.EventHandler;
import com.teampulse.security.NodeType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * habit-service's event consumers (routing.yaml: queue {@code habit-service}). The generic
 * {@code node_ref} handlers from the platform run alongside these for the same OrgNode events.
 */
@Configuration(proxyBeanMethods = false)
public class HabitEventHandlers {

    /** A new organization gets the default activity catalog. */
    @Bean
    EventHandler<OrgNodeCreated> seedCatalogForNewOrganization(ActivityTypeService catalog) {
        return EventHandler.of("seedCatalog", EventTypes.ORG_NODE_CREATED, OrgNodeCreated.class, e -> {
            if (NodeType.ORG.name().equals(e.data().nodeType())) {
                catalog.seedDefaults();
            }
        });
    }

    /** Goals of an archived node are closed (Backend.md §5.3). */
    @Bean
    EventHandler<OrgNodeArchived> archiveGoalsOfArchivedNode(TeamGoalService teamGoals) {
        return EventHandler.of("archiveGoals", EventTypes.ORG_NODE_ARCHIVED, OrgNodeArchived.class,
                e -> teamGoals.archiveForNode(e.data().nodeId()));
    }

    /** Keeps goal node paths current so eligibility checks follow moved teams. */
    @Bean
    EventHandler<OrgNodeMoved> rebaseGoalPaths(TeamGoalRepository goals) {
        return EventHandler.of("rebaseGoalPaths", EventTypes.ORG_NODE_MOVED, OrgNodeMoved.class,
                e -> goals.rebaseNodePaths(e.data().oldPath(), e.data().newPath()));
    }

    /** Erasure saga step (ADR-030). */
    @Bean
    EventHandler<EmployeeOffboarded> eraseOffboardedEmployee(HabitErasureService erasure) {
        return EventHandler.of("erasure", EventTypes.EMPLOYEE_OFFBOARDED, EmployeeOffboarded.class,
                e -> erasure.erase(e.data().employeeId()));
    }
}
