package com.teampulse.tracking.infrastructure.habit;

import com.teampulse.events.HabitEvents.HabitSnapshot;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.util.UUID;

/** Declarative client of habit-service's internal API (Spring HTTP Service Client, P2.5). */
@HttpExchange("/internal/v1/habits")
public interface HabitClient {

    @GetExchange("/{id}")
    HabitSnapshot habit(@PathVariable UUID id, @RequestHeader("X-Org-Id") UUID orgId);
}
