# Runbook: Lambda errors

**Signal.** Errors of a TeamPulse function.

**Steps**

1. Read the function's JSON logs (Powertools layout) for the failing `eventType`.
2. Partial batch failures retry only the failing messages; persistent failures end in the DLQ (see dlq-redrive).

**After the incident.** Record the timeline and the fix in the incident log; update this runbook if a step was missing.
