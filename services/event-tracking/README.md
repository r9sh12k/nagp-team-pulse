# services/event-tracking

The Event Tracking bounded context (Backend.md §5.4, Phase 3, case-study steps ③④⑤).

| Module | Kind | Purpose |
|---|---|---|
| `service/` | ECS service | Activity logging, outbox, retraction, history, progress and streak reads |
| `functions/streak-calculator/` | Lambda (Java 25, SnapStart) | Day totals and recomputed streaks in `tp-streaks`; emits `StreakUpdated` / `StreakMilestoneReached` |

## event-tracking-service

- `POST /api/v1/activities` requires `Idempotency-Key` (same key + body → original response, different
  body → 422). Validates ownership (404 for foreign habits), unit, per-event/per-day bounds, not in the
  future, at most 7 days old; computes the local date in the employee's timezone.
- The activity row (monthly-partitioned `activity_event`) and `ActivityCompleted` (with org-path and
  target snapshots) are written **in one transaction** via the outbox — no accepted activity is lost.
- Habit validation uses a local projection; on a miss it calls habit-service through a circuit breaker
  (503 + `Retry-After` when habit-service is down).
- `DELETE /api/v1/activities/{id}` retracts within 24 h (`ActivityRetracted`); idempotent.
- `GET /api/v1/me/activities`, `/me/progress?date` (progress rings), `/me/streaks`.
- `GET /internal/v1/reports/daily-counts` for insight reconciliation (`internal:tracking.read`).

## streak-calculator

Idempotent day-sum update (marker in the same DynamoDB transaction), then the streak is **recomputed**
from day items — robust to duplicates, out-of-order events and retractions. Daily and weekly (ISO week)
habits; each day keeps the target that applied when it was logged.

## Build

```bash
# from the repository root
./mvnw -pl services/event-tracking/service,services/event-tracking/functions/streak-calculator -am verify
# ↑ the service and its Lambdas, plus the platform modules they use (Testcontainers tests need Docker)
docker compose -f deployment/local/docker-compose.yml up -d --build event-tracking   # run the change in the local stack
```

The Lambda package is `functions/streak-calculator/target/*-lambda.jar` (uploaded to S3 by CI).
