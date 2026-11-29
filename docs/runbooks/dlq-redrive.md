# Runbook: Messages in a DLQ

**Signal.** A consumer failed the same message 5 times (ADR-015).

**Steps**

1. Identify the consumer from the alarm name and read its logs around the first receive (`eventId`, `eventType` in the MDC).
2. Inspect a message without consuming it: `aws sqs receive-message --queue-url <dlq> --visibility-timeout 0`.
3. Fix the cause (bug, missing projection, poison payload). Never edit message bodies.
4. Redrive: `aws sqs start-message-move-task --source-arn <dlq-arn> --destination-arn <queue-arn>`. Handlers are idempotent, so redriving already-applied events is safe.

**After the incident.** Record the timeline and the fix in the incident log; update this runbook if a step was missing.
