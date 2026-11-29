# TeamPulse

**Repository:** https://github.com/r9sh12k/nagp-team-pulse

```bash
git clone https://github.com/r9sh12k/nagp-team-pulse.git
cd nagp-team-pulse
```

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

| I want to… | Go to |
|---|---|
| Run it on my machine | [Quick start](#quick-start-run-it-locally) · [docs/local-deployment.md](docs/local-deployment.md) |
| Understand the architecture | [Architecture overview](#architecture-overview) · [docs/architecture.md](docs/architecture.md) |
| See how people use it | [docs/user-workflows.md](docs/user-workflows.md) |
| Call the API | [API documentation](#api-documentation): Swagger UI, OpenAPI specs, Postman |
| See the AWS network | [docs/networking.md](docs/networking.md) · [draw.io diagram](docs/diagrams/network-architecture.drawio) |
| Deploy to AWS | [docs/aws-deployment.md](docs/aws-deployment.md) |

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

The API's Swagger UI is then at **http://localhost:5173/swagger/** (sign in to the app first to use *Try it out*).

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

## Architecture overview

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

More detail:
- [docs/architecture.md](docs/architecture.md): components, flows, local vs AWS, deployment model, security.
- [docs/user-workflows.md](docs/user-workflows.md): diagrams of what each role does and what happens behind it.
- [docs/networking.md](docs/networking.md): VPC, subnets, NACLs, security groups and endpoints, with the draw.io
  diagram.

## API documentation

All 68 endpoints go through web-bff on one origin (`/bff/*` for the session, `/api/v1/*` for the services).

| | |
|---|---|
| **Swagger UI** | http://localhost:5173/swagger/ (local stack; one dropdown entry per service) |
| **OpenAPI 3.1 specs** | [docs/api/openapi/](docs/api/openapi/): one file per service |
| **Postman** | [docs/api/postman/](docs/api/postman/): collection + local environment; run the *Sign in* folder first |
| **Endpoint reference** | [docs/api/endpoints.md](docs/api/endpoints.md) |
| **How to call the API** | [docs/api/README.md](docs/api/README.md): session, CSRF, errors, pagination, ETags, idempotency |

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
cd web && node e2e/swagger.mjs                         # Swagger UI renders and Try it out works
python3 deployment/local/scripts/api_docs.py           # regenerate the OpenAPI specs, Postman collection, endpoints.md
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

How each part reaches AWS: services as Docker images (ECR → ECS rolling deploy), Lambdas as jars (S3 → new version
→ `live` alias), the web app as static files (S3 + CloudFront). Details and rollback: [docs/aws-deployment.md §0](docs/aws-deployment.md#0-how-the-code-gets-to-ecs-lambda-and-s3).

A dev environment costs about **$290/month**.

## Documentation

| Document | Contents |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Components, flows, local-vs-AWS mapping, deployment model, security |
| [docs/local-deployment.md](docs/local-deployment.md) | Running locally: requirements, commands, testing, troubleshooting |
| [docs/aws-deployment.md](docs/aws-deployment.md) | AWS: how code reaches ECS/Lambda/S3, bootstrap, configuration, CI, release, operations, cost |
| [docs/networking.md](docs/networking.md) | AWS networking: VPC, subnets, NACLs, security groups, endpoints ([draw.io](docs/diagrams/network-architecture.drawio)) |
| [docs/user-workflows.md](docs/user-workflows.md) | User workflows per role, with diagrams |
| [docs/api/README.md](docs/api/README.md) | API documentation: Swagger UI, OpenAPI specs, Postman collection, endpoint reference |
| [docs/Backend.md](docs/Backend.md) | Full backend design: domain, APIs, data, events, security, observability, phases |
| [docs/DECISIONS.md](docs/DECISIONS.md) | Architecture decision records ADR-001 … ADR-032 |
| [docs/runbooks/](docs/runbooks/) | One runbook per alarm |
| [docs/backend-architecture.drawio](docs/backend-architecture.drawio) | Design diagrams: context, data, events (open with draw.io / diagrams.net) |
| [docs/Case_Study_2_TeamPulse.pdf](docs/Case_Study_2_TeamPulse.pdf) | The original requirements |
