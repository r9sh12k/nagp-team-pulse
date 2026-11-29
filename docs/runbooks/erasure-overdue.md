# Runbook: Erasure not confirmed within 30 days

**Signal.** `erasure_overdue_requests` (ADR-030).

**Steps**

1. Find missing confirmations: `SELECT r.employee_id, c.service FROM erasure_request r LEFT JOIN erasure_confirmation c USING (employee_id) WHERE r.completed_at IS NULL;`
2. Check the missing service's DLQ for its `EmployeeOffboarded` message and redrive it.
3. This is a privacy obligation: escalate to the privacy office if it cannot be resolved within a week.

**After the incident.** Record the timeline and the fix in the incident log; update this runbook if a step was missing.
