# Runbook: Outbox lag > 60 s

**Signal.** `outbox_oldest_age_seconds` of a producer (ADR-016).

**Steps**

1. Check the producer's logs for `Outbox entry ... not published` and the `last_error` column: `SELECT event_type, attempts, last_error FROM outbox WHERE published_at IS NULL ORDER BY occurred_at LIMIT 20;`
2. EventBridge throttling or permission errors: verify the task role allows `events:PutEvents` on `teampulse-bus` and the VPC endpoint for `events` is healthy.
3. Rows at `attempts >= 20` are parked: fix the cause, then `UPDATE outbox SET attempts = 0, next_attempt_at = now() WHERE published_at IS NULL;`.
4. No data is lost while rows are pending; consumers de-duplicate on the event id after recovery.

**After the incident.** Record the timeline and the fix in the incident log; update this runbook if a step was missing.
