# services/challenge

The Challenge bounded context: fair, privacy-safe team competition (Backend.md §5.5, Phase 4).

| Module | Kind | Purpose |
|---|---|---|
| `challenge-table/` | library | Key schema of `tp-challenge`, shared by reader and writers |
| `service/` | ECS service | Lifecycle, enrollment, leaderboards, badge definitions, hourly close-out |
| `functions/challenge-progress/` | Lambda | Scores activities into individual and team progress |
| `functions/badge-evaluator/` | Lambda | Evaluates published badge rules; awards each badge exactly once |

## Rules

- Lifecycle DRAFT → PUBLISHED → ACTIVE → COMPLETED (CANCELLED from any open state); only drafts are
  editable; creators need CHALLENGE_MANAGE on the scope node (403 otherwise).
- Challenges cannot use sensitive activity types (rule P4).
- Joining: home node under the scope, team = ancestor at the challenge's team level (snapshot);
  `Idempotency-Key` required. Ineligible callers get 404.
- Leaderboard: per-capita team score with participation rate; teams below k = 5 members are shown as
  "not enough participants" and never scored. Individual board shows **opted-in aliases only** — others
  are physically absent from the sparse GSI (rule P3).
- Scoring metrics SUM_QUANTITY / ACTIVE_DAYS / COUNT_EVENTS with a per-participant daily cap; every
  write is one DynamoDB transaction including an idempotency marker; retractions reverse exactly what
  was awarded.
- Close-out runs once the last day has ended in every timezone plus 24 h grace; final standings are
  stored and `ChallengeCompleted` carries the podium.

## API

`/api/v1/challenges/**` (list with `view=eligible|managed`, create, edit, publish, cancel),
`/api/v1/challenges/{id}/enrollments[/me]`, `/api/v1/challenges/{id}/leaderboard?type=team|individual`,
`/api/v1/challenges/{id}/progress/me`, `/api/v1/me/badges`, `/api/v1/badge-definitions/**` (WELLNESS_ADMIN).

## Build

```bash
# from the repository root
./mvnw -pl services/challenge/service,services/challenge/functions/challenge-progress,services/challenge/functions/badge-evaluator -am verify
# ↑ the service and its Lambdas, plus the platform modules they use (Testcontainers tests need Docker)
docker compose -f deployment/local/docker-compose.yml up -d --build challenge   # run the change in the local stack
```
