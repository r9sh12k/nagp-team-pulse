# Runbook: Oldest message older than 5 minutes

**Signal.** A consumer is slower than its input.

**Steps**

1. Check consumer health (ECS running tasks / Lambda throttles and errors).
2. For Lambdas, raise `maximum_concurrency` carefully: team counters are the only shared DynamoDB keys (Backend.md §16).
3. For services, autoscaling on CPU may lag a burst; scale out manually and review the target-tracking settings.

**After the incident.** Record the timeline and the fix in the incident log; update this runbook if a step was missing.
