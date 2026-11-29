# Running TeamPulse locally

The whole platform runs in Docker on one machine: 7 services, the 4 Lambdas, the SPA, and local stand-ins for
every AWS service. It needs no AWS account and no cloud credentials, and nothing leaves the machine.

## 1. Requirements

| | Minimum |
|---|---|
| Docker | Docker Desktop (Windows / macOS) or Docker Engine + Compose v2 (Linux) |
| Memory for Docker | **6 GB** (the stack uses about 4.5 GB) |
| Disk | about 10 GB (images + build cache) |
| Free ports | `5173` (app), `8025` (Mailpit), `5432`, `8000`, `9324` (infra, for debugging) |

You don't need Java, Maven or Node on the host: everything is built inside Docker.
Python 3 is needed only to run the smoke test from the host.

## 2. Start

```bash
./deployment/local/start.sh          # macOS / Linux / WSL / Git Bash
.\deployment\local\start.ps1         # Windows PowerShell
```

The script runs three steps:

1. Builds the backend once from source: a multi-stage Dockerfile builds the Maven reactor, then makes one image
   per service. It also builds the SPA into the nginx gateway image.
2. Starts the stack and waits for every service's health check.
3. Runs the **seed** job, which creates the demo organisation through the real APIs, and prints the URLs.

The first start takes about 10–15 minutes, mostly downloads and the Maven build. Later starts take 1–2 minutes.
The same thing without the script:

```bash
docker compose -f deployment/local/docker-compose.yml up -d --build
```

Open **http://localhost:5173** and sign in. All demo users are listed in the root [README](../README.md#demo-users);
every one of them uses the password `TeamPulse@2026`.

| URL | What |
|---|---|
| http://localhost:5173 | The app |
| http://localhost:5173/swagger/ | Swagger UI for every service's API (sign in to the app first to use *Try it out*) |
| http://localhost:8025 | Mailpit: every email the app sends |

Postman users: import [docs/api/postman/](api/postman/) and run its *Sign in* folder ([API docs](api/README.md)).

## 3. What runs

```
                        http://localhost:5173  (one origin, like CloudFront)
                                   │
                ┌──────────────── edge (owns the port + network namespace) ─────────────────┐
                │  gateway (nginx)   /           → SPA files                                │
                │                    /bff /api   → web-bff (127.0.0.1:8088)                 │
                │                    /auth /.well-known → identity:8080                     │
                │  web-bff           discovers the issuer at http://localhost:5173          │
                └───────────────────────────────────────────────────────────────────────────┘
   identity:8080  habit:8082  event-tracking:8083  challenge:8084  insight:8085  notification:8086
   postgres:5432 (one DB per service)   dynamodb:8000   elasticmq:9324   mailpit:8025
   event-router:4010  — EventBridge + SQS fan-out + the 4 Lambdas in-process + scheduler ticks
```

| Container | Stands in for | Notes |
|---|---|---|
| `edge` + `gateway` | CloudFront + ALB | Same routes and the same security headers / CSP as CloudFront (`gateway/security-headers.conf`). Also serves Swagger UI at `/swagger/` (local only). `edge` only owns port 5173, so the gateway can be rebuilt without disturbing web-bff |
| `postgres` | RDS PostgreSQL 18 | `config/postgres-init.sql` creates each service's database with its `*_migrator` and `*_app` users, as the RDS bootstrap does |
| `dynamodb` | DynamoDB | Data persisted in a volume |
| `elasticmq` | SQS | One queue (+DLQ) per consumer, created by the router from `routing.yaml` |
| `event-router` | EventBridge, Lambda, Scheduler | Reads **the same** `deployment/aws/events/routing.yaml` as Terraform |
| `mailpit` | SES | Every email the app sends: **http://localhost:8025** |
| `seed` | — | One-off job, idempotent; exits when the demo data is ready |

Services use the `local` profile: migrations run at start-up and identity-service uses an ephemeral signing key.
After identity-service restarts, sign in again.

## 4. Everyday commands

All commands run from the repository root. `dc` is short for `docker compose -f deployment/local/docker-compose.yml`.

| Task | Command |
|---|---|
| Status | `dc ps` |
| Logs of one service | `dc logs -f habit` |
| Rebuild after a backend change | `dc up -d --build habit` (any service name) |
| Rebuild after a web change | `dc up -d --build gateway` |
| Re-run the seed (idempotent) | `dc up -d seed` — reset everyone's password to the demo one: `dc run --rm seed python seed-demo.py --reset-passwords` |
| Stop (keep data) | `./deployment/local/stop.sh` · `.\deployment\local\stop.ps1` |
| Reset all data | `./deployment/local/stop.sh --reset` · `.\deployment\local\stop.ps1 -Reset` — the next start reseeds |
| Connect to PostgreSQL | `dc exec postgres psql -U tp_admin -d habit_db` (local-only password `tp_admin`) |

## 5. Test it

```bash
python3 deployment/local/scripts/smoke-test.py     # 27 API checks through the gateway (login, events, privacy, CSRF)
cd web && npm ci && node e2e/login.mjs             # 18 browser checks: login, lockout, password change, sign-out
```

Unit, architecture and integration tests don't need the stack: `./mvnw verify` starts its own Testcontainers, and
`cd web && npm run verify` runs the web checks.

## 6. Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `start` stops with *container … is unhealthy* | Usually not enough memory for Docker on first boot. Give Docker 6 GB, then run `start` again (it resumes) |
| Port 5173 already in use | Stop whatever uses it (often a `npm run dev` left running), or change the left side of `edge`'s `ports` |
| Signed out after a restart | Expected: identity-service uses a new ephemeral signing key at each start |
| No reminder emails | Reminders follow the 15-minute tick; locally `TP_TICK_SPEEDUP=15` makes it fire every minute. Check Mailpit and `dc logs event-router` |
| Want a completely fresh start | `./deployment/local/stop.sh --reset`, then `start` |
| `docker compose wait` is unknown | Not needed: the scripts use `docker wait`, which works with any Compose v2 version |

## 7. Differences from AWS

The local stack runs the same images and code paths. These are the only deliberate differences:

- **Secrets** are fixed development values from `application-local.yml`, and the signing key is ephemeral.
- **Sizes:** one container per service; no autoscaling, Multi-AZ or WAF.
- **Lambdas** run in-process in the router, not as separate functions. Handlers, batching, partial failure and
  idempotency behave the same.
- **No TLS:** cookies are not `Secure` on `http://localhost`.

The full mapping is in [architecture.md §4](architecture.md#4-local-vs-aws--same-code-different-wiring).
