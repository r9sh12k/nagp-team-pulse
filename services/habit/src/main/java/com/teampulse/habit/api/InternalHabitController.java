package com.teampulse.habit.api;

import com.teampulse.events.HabitEvents.HabitSnapshot;
import com.teampulse.habit.application.HabitService;
import com.teampulse.persistence.tenant.TenantContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Internal habit lookup used by event-tracking-service only on a projection miss (P2.5). Requires a
 * client-credentials token with {@code internal:habit.read}; never routed by the BFF. The response is
 * the same snapshot the {@code Habit*} events carry, so the consumer has a single mapping.
 */
@RestController
@RequestMapping("/internal/v1/habits")
public class InternalHabitController {

    public static final String ORG_HEADER = "X-Org-Id";

    private final HabitService habits;

    public InternalHabitController(HabitService habits) {
        this.habits = habits;
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('SCOPE_internal:habit.read')")
    public HabitSnapshot habit(@PathVariable UUID id, @RequestHeader(ORG_HEADER) UUID orgId) {
        return TenantContext.callInTenant(orgId, () -> habits.snapshot(id));
    }
}
