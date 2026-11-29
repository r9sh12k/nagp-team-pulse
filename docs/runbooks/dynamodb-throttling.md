# Runbook: DynamoDB throttling

**Signal.** `ThrottledRequests` > 0 for 5 minutes.

**Steps**

1. On-demand tables throttle on hot partitions: look for one very large team counter (`CHT#<challenge>`).
2. Lower the consuming Lambda's maximum concurrency temporarily; plan write-sharding of team counters if it recurs (Backend.md §16).

**After the incident.** Record the timeline and the fix in the incident log; update this runbook if a step was missing.
