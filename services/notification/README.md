# services/notification

Timely, respectful nudges (Backend.md §5.7, Phase 6, case-study step ⑧).

## Responsibilities

- **Projections** — recipients (`Employee*`), reminder schedules (`Habit*`), "done today" markers
  (`ActivityCompleted`).
- **Messages** — badge awarded, streak milestones, 50 % / 100 % of a challenge goal, new challenge
  (fan-out to everyone homed under the scope, in pages), podium at challenge close-out. A reference key
  per (recipient, message) makes every notification exactly-once despite redelivery.
- **Reminders** — 15-minute Scheduler tick; reminders due in the slot by local time (DST-safe), skipped
  if the habit was already logged today; one per habit and day.
- **Email** — table-backed dispatch queue claimed with `SKIP LOCKED`, quiet hours respected, SES behind
  a circuit breaker and send-rate limit; failures stay pending with backoff (nothing is lost during an
  SES outage); bounces/complaints from SES feedback suppress the address. SMTP to Mailpit locally.
- **Retention** — inbox 90 days; erasure on `EmployeeOffboarded`.

## API (self only)

`GET /api/v1/me/notifications?unread&cursor` (includes the unread count),
`POST /api/v1/me/notifications/{id}/read`, `POST /api/v1/me/notifications/read-all`,
`GET/PUT /api/v1/me/notification-preferences` (email on/off, quiet hours, per-type email opt-outs).

## Run

```bash
# from the repository root
./mvnw -pl services/notification -am verify      # this context's tests (Testcontainers tests need Docker)
docker compose -f deployment/local/docker-compose.yml up -d --build notification   # run the change in the local stack
```
