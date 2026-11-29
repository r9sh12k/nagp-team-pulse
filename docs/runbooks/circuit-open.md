# Runbook: Circuit breaker open > 2 min

**Signal.** `resilience4j_circuitbreaker_state{state=open}`.

**Steps**

1. The named downstream is failing or slow; check its health and latency.
2. Do not raise timeouts to 'fix' it: the breaker protects the caller's threads and the user experience.

**After the incident.** Record the timeline and the fix in the incident log; update this runbook if a step was missing.
