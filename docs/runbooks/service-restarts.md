# Runbook: Running tasks below minimum / restarts

**Signal.** ECS task-stopped events and `RunningTaskCount` (Backend.md §9.3).

**Steps**

1. Read the stop reason in `/aws/events/<cluster>/task-stopped` (OOM, failed health check, deployment).
2. Failed health check right after a deployment: the deployment circuit breaker rolls back automatically; confirm and investigate the image.
3. OOM (`ExitOnOutOfMemoryError`): inspect heap metrics; raise memory or fix the leak.

**After the incident.** Record the timeline and the fix in the incident log; update this runbook if a step was missing.
