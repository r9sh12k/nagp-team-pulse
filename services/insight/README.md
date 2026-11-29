# services/insight

The Insight bounded context: useful analytics that never expose individuals (Backend.md §5.6,
Phase 5, case-study steps ⑥⑦).

| Module | Kind | Purpose |
|---|---|---|
| `insight-table/` | library | Key schema and day/week/month period arithmetic of `tp-insights` |
| `service/` | ECS service | Read API; owns no relational database |
| `functions/insight-aggregator/` | Lambda | Personal daily items and rollups for every ancestor node |

## Privacy rules

- **P1** personal trends are owner-only (subject from the token).
- **P2** every shared figure needs ≥ k = 5 distinct participants, otherwise **all** its numbers are
  hidden; breakdowns apply complementary suppression so a hidden cell cannot be derived by subtraction.
- **P4** sensitive types exist only in personal items, never in shared rollups.
- **P5** no endpoint returns another person's rows; participants are counted with HMAC markers.
- Nodes outside the caller's INSIGHT_VIEW_AGGREGATES grants answer 404.

## API

| Method & path | Who |
|---|---|
| `GET /api/v1/me/insights/trends?from&to&activityType&granularity` | self |
| `GET /api/v1/insights/nodes/{id}/trends` | TEAM_LEAD / MANAGER / WELLNESS_ADMIN in scope |
| `GET /api/v1/insights/nodes/{id}/children?period` | same |
| `GET /api/v1/insights/team-goals/{id}/progress?date` | goal members, viewers in scope |

A daily job compares event counts with event-tracking (`insight_reconciliation_drift_pct`, alarm > 0.5 %).

## Build

```bash
# from the repository root
./mvnw -pl services/insight/service,services/insight/functions/insight-aggregator -am verify
# ↑ the service and its Lambdas, plus the platform modules they use (Testcontainers tests need Docker)
docker compose -f deployment/local/docker-compose.yml up -d --build insight   # run the change in the local stack
```

The aggregator reads its HMAC key from `TP_PARTICIPANT_HMAC_KEY` (local) or the Secrets Manager secret
in `TP_PARTICIPANT_HMAC_KEY_SECRET` — lazily, never during SnapStart init.
