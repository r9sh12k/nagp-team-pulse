# services/habit

Personal goals and team goals, with privacy built in (Backend.md §5.3, Phase 2).

## Responsibilities

- **Activity catalog** — types with unit, per-event/per-day bounds and a `sensitive` flag; defaults are
  seeded when an organization is created. Sensitive types (SLEEP, MOOD) never reach team aggregates.
- **Private habits** — owner-only: every lookup is by `(id, owner)`, so another person's habit answers
  404. Target, DAILY/WEEKLY period, schedule days, reminder time; ETag/If-Match on updates.
- **Team goals** — created by TEAM_LEAD/MANAGER/WELLNESS_ADMIN for a node inside their grant (403
  outside); employees homed under the node can join or leave (404 for everyone else).
- **Uniform filters** — `activityType`, `status`, `from`/`to`, `q`, cursor pagination.

## API

| Method & path | Who |
|---|---|
| `GET /api/v1/activity-types`, `PUT …/{code}` | all · WELLNESS_ADMIN |
| `GET/POST /api/v1/habits`, `GET/PATCH/DELETE …/{id}` | self |
| `GET/POST /api/v1/team-goals`, `PATCH/DELETE …/{id}`, `POST/DELETE …/{id}/participants/me` | members · managers |
| `GET /internal/v1/habits/{id}` | `internal:habit.read` (event-tracking, projection miss only) |

## Events

Publishes `Habit{Created,Updated,Archived}`, `TeamGoal{Created,Updated,Archived}`, `ActivityTypeChanged`
(event-carried state with versions). Consumes `OrgNode*` (node directory, goal paths, archive) and
`EmployeeOffboarded` (erasure → `ErasureCompleted`).

## Run

```bash
# from the repository root
./mvnw -pl services/habit -am verify      # this context's tests (Testcontainers tests need Docker)
docker compose -f deployment/local/docker-compose.yml up -d --build habit   # run the change in the local stack
```
