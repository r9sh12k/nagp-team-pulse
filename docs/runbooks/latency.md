# Runbook: p95 latency > 500 ms

**Signal.** ALB `TargetResponseTime` p95.

**Steps**

1. Find the slow routes via `http.server.requests` p95 per URI in CloudWatch.
2. Check RDS (CPU, connections, slow query log) and DynamoDB throttling.
3. An open circuit breaker answers fast with 503; slowness usually means a dependency is degrading before the circuit opens.

**After the incident.** Record the timeline and the fix in the incident log; update this runbook if a step was missing.
