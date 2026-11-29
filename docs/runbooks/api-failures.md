# Runbook: 5xx above 1 %

**Signal.** ALB 5xx / requests.

**Steps**

1. Group errors by service and route; Problem Details bodies carry `traceId` — follow it in X-Ray.
2. 503 + `dependency-unavailable` is a resilience fallback; fix the dependency, not the caller.
3. 500 `internal-error` is unexpected: the service log has the stack trace for the `traceId`.

**After the incident.** Record the timeline and the fix in the incident log; update this runbook if a step was missing.
