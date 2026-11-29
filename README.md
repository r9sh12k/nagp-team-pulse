# TeamPulse

An internal wellness and team-engagement platform. Employees:

- log activities and habits;
- join challenges and team goals;
- earn streaks and badges;
- see their own progress.

Managers and wellness admins get team analytics that are **privacy-preserving**: no number is shown for a group of
fewer than 5 people.

The platform has these parts:

- Seven Spring Boot microservices (Java 25, Spring Boot 4.1) and four event-driven AWS Lambdas.
- A SvelteKit single-page app.
- A one-command local setup.
- Terraform plus GitHub Actions for AWS.

---

## Quick start: run it locally

Requires only **Docker**, with 6 GB of memory for Docker.

```bash
./deployment/local/start.sh          # macOS / Linux / WSL / Git Bash
.\deployment\local\start.ps1         # Windows PowerShell
```

The script builds everything from source, starts the stack, loads demo data and prints:

```
TeamPulse is running:   http://localhost:5173
Sign in:                admin@teampulse.local / TeamPulse@2026
Emails (Mailpit):       http://localhost:8025
```

The first run takes about 10–15 minutes (downloads and the Maven build); later runs take 1–2 minutes.
Stop with `./deployment/local/stop.sh` (add `--reset` to wipe the data).
Details and troubleshooting: [docs/local-deployment.md](docs/local-deployment.md).

## Demo users

Every demo account uses the password **`TeamPulse@2026`** (local only). People sign in with email and password on
TeamPulse's own login page.

| Person | Email | Role | Team | Try |
|---|---|---|---|---|
| TeamPulse Admin | `admin@teampulse.local` | Org admin | Acme Group | Organization, People, Access, Audit log |
| Priya Sharma | `priya.sharma@teampulse.local` | Wellness admin (whole org) | Digital Engineering | Activity catalog, Badges, all team analytics |
| Marcus Chen | `marcus.chen@teampulse.local` | Manager | Digital Engineering | Challenges they run, team analytics, team goals |
| Aisha Khan | `aisha.khan@teampulse.local` | Team lead | Phoenix | Phoenix team goal, Phoenix analytics |
| Daniel Brooks | `daniel.brooks@teampulse.local` | Employee | Phoenix | Habits, challenge leaderboard, team goal |
| Emma Wilson | `emma.wilson@teampulse.local` | Employee | Phoenix | |
| Liam Patel | `liam.patel@teampulse.local` | Employee | Phoenix | |
| Sofia Garcia | `sofia.garcia@teampulse.local` | Employee | Phoenix | |
| Noah Kim | `noah.kim@teampulse.local` | Employee | Phoenix | |
| Olivia Martin | `olivia.martin@teampulse.local` | Employee | Phoenix | |
| Ethan Lee | `ethan.lee@teampulse.local` | Employee | Orion | Orion has 2 people, so its team numbers stay hidden (k = 5) |
| Mia Rossi | `mia.rossi@teampulse.local` | Employee | Orion | |

The organisation is Acme Group → Digital Engineering (business unit) → Contoso (account) → the Phoenix
(7 people) and Orion (2 people) project teams. The seed also creates:

- the live **December Step-Up** challenge, with an opt-in leaderboard;
- the **Phoenix 250k steps** team goal;
- a daily-walk habit for every team member;
- a week of logged steps.

**Sign-in and passwords:**

- Passwords are stored as bcrypt hashes.
- 5 wrong attempts lock the account for 15 minutes.
- Error messages never reveal whether an email exists.
- Admins set or reset passwords in *Admin → People*. A reset also unlocks the account.
- Everyone can change their own in *Profile → Password*.

## Architecture

```
Browser ── CloudFront (+WAF) ──┬── S3 (SPA)
                               └── ALB ──┬── /bff/*, /api/*          → web-bff ──(JWT)──► services
                                         └── /auth/*, /.well-known/* → identity-service
services ── outbox ──► EventBridge ──► SQS per consumer (+DLQ) ──► services / Lambdas
Lambdas ──► DynamoDB (tp-streaks, tp-challenge, tp-insights) ◄── read by their context's service
services ──► RDS PostgreSQL 18 (one database per service)
```

| Service | Responsibility |
|---|---|
| `identity` | OAuth 2.1 authorization server and login page; org hierarchy (Org → BU → Account → Project); people; scoped roles; audit; erasure |
| `habit` | Activity catalog, private habits, team goals |
| `event-tracking` | Activity capture, progress and streaks (+ `streak-calculator` λ) |
| `challenge` | Challenges, enrolment, leaderboards, badges (+ `challenge-progress`, `badge-evaluator` λ) |
| `insight` | k-anonymous team analytics (+ `insight-aggregator` λ) |
| `notification` | Inbox, preferences, reminders, milestones, email |
| `web-bff` | The browser's only backend: session, CSRF, token relay. The browser never holds a token |

Locally, the same images run in Docker Compose. An nginx gateway stands in for CloudFront and the ALB, and a local
event router stands in for EventBridge and the Lambdas. DynamoDB Local, ElasticMQ and Mailpit stand in for
DynamoDB, SQS and SES.

More detail: [docs/architecture.md](docs/architecture.md).

## Repository layout

```
├── platform/              shared build config (tp-parent) and starters — infrastructure only, no domain logic
├── services/              one directory per bounded context: the service and its Lambdas
│   ├── identity/  habit/  notification/  web-bff/
│   ├── event-tracking/    service/ + functions/streak-calculator
│   ├── challenge/         challenge-table/ + service/ + functions/{challenge-progress, badge-evaluator}
│   └── insight/           insight-table/ + service/ + functions/insight-aggregator
├── web/                   SvelteKit 3 / Svelte 5 SPA (+ e2e browser checks)
├── deployment/
│   ├── local/             docker-compose.yml, start/stop scripts, gateway (nginx), event-router, seed + smoke test
│   └── aws/               Terraform: bootstrap/, modules/, stacks/teampulse, envs/{dev,staging,prod},
│                          events/routing.yaml (event routing for both AWS and local)
├── docs/                  architecture, local + AWS deployment, design (Backend.md), ADRs, runbooks
├── .github/workflows/     ci.yml (test, build, publish) · release.yml (deploy one commit to one environment)
└── pom.xml                Maven reactor for platform, services and the local router
```

## Development

Building and testing on the host needs JDK 25 (or 21 with `-Djava.version=21`) and Node 22. Integration tests also
need Docker.

```bash
./mvnw verify                          # all modules: unit, ArchUnit, Testcontainers integration tests
./mvnw -pl services/habit -am verify   # one service + the platform modules it uses
# multi-module contexts list their modules: -pl services/challenge/service,services/challenge/functions/... -am
cd web && npm ci && npm run verify     # svelte-check, unit tests, production build
```

Against the running local stack:

```bash
python3 deployment/local/scripts/smoke-test.py         # 27 end-to-end API checks
cd web && node e2e/login.mjs                           # 18 browser checks (sign-in, lockout, passwords)
docker compose -f deployment/local/docker-compose.yml up -d --build habit     # rebuild one service
docker compose -f deployment/local/docker-compose.yml up -d --build gateway   # rebuild the web app
```

## Deploying to AWS

The full guide is [docs/aws-deployment.md](docs/aws-deployment.md). In short:

1. **Bootstrap the account once.** `deployment/aws/bootstrap` creates the state buckets, ECR, the artifact
   bucket and the GitHub OIDC roles. Copy its outputs into GitHub variables.
2. **Configure** `deployment/aws/envs/<env>/terraform.tfvars`: domain, certificates, the first admin's email.
3. **Push to `main`.** CI tests everything and publishes one image per service and one jar per Lambda, tagged
   with the commit.
4. **Run Actions → release → `<env>`.** It runs, in order: secrets, database bootstrap, migrations, ECS services,
   Lambda `live` aliases, then the SPA to S3 + CloudFront.

A dev environment costs about **$290/month**.

## Documentation

| Document | Contents |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Components, flows, local-vs-AWS mapping, deployment model, security |
| [docs/local-deployment.md](docs/local-deployment.md) | Running locally: requirements, commands, testing, troubleshooting |
| [docs/aws-deployment.md](docs/aws-deployment.md) | AWS: bootstrap, configuration, CI, release steps, operations, cost |
| [docs/Backend.md](docs/Backend.md) | Full backend design: domain, APIs, data, events, security, observability, phases |
| [docs/DECISIONS.md](docs/DECISIONS.md) | Architecture decision records ADR-001 … ADR-032 |
| [docs/runbooks/](docs/runbooks/) | One runbook per alarm |
| [docs/backend-architecture.drawio](docs/backend-architecture.drawio) | Diagrams (open with draw.io / diagrams.net) |
| [docs/Case_Study_2_TeamPulse.pdf](docs/Case_Study_2_TeamPulse.pdf) | The original requirements |
