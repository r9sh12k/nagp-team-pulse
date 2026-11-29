package com.teampulse.events;

import java.time.Instant;

/**
 * Payload of the time-based ticks that EventBridge Scheduler sends to SQS (ADR-021).
 * Consumers compute due work from their own data and are idempotent per (item, slot), so a tick
 * delivered twice is harmless.
 *
 * @param scheduledTime the slot the tick belongs to (from {@code <aws.scheduler.scheduled-time>})
 */
public record SchedulerTick(Instant scheduledTime) {
}
