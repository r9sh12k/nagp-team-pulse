# TeamPulse — Architecture

TeamPulse is an internal wellness and team-engagement platform. Employees log activities and habits, join
challenges and team goals, and earn badges and streaks. Managers and wellness admins see team analytics that are
**k-anonymous**: no number is shown for a group of fewer than 5 people.

This page is the overview. The full design is in [`Backend.md`](Backend.md), every decision with its
alternatives is in [`DECISIONS.md`](DECISIONS.md) (ADR-001 … ADR-032), and the diagrams are in
[`backend-architecture.drawio`](backend-architecture.drawio).

## 1. System at a glance

```mermaid
flowchart LR
  B[Browser<br/>SvelteKit SPA] -->|one origin| CF[CloudFront + WAF]
  CF -->|"/ (static)"| S3[(S3: SPA)]
  CF -->|"/bff/* /api/*"| ALB[ALB]
  CF -->|"/auth/* /.well-known/*"| ALB
  ALB --> BFF[web-bff]
  ALB --> ID[identity-service<br/>OAuth 2.1 server + org]
  BFF -->|Bearer JWT| HAB[habit-service]
  BFF --> TRK[event-tracking-service]
  BFF --> CH[challenge-service]
  BFF --> INS[insight-service]
  BFF --> NOT[notification-service]
  BFF --> ID
  subgraph Events
    EB{{EventBridge bus}} --> Q[[SQS queue + DLQ<br/>per consumer]]
  end
  ID & HAB & TRK & CH & NOT -->|outbox| EB
  Q --> ID & HAB & TRK & CH & NOT
  Q --> L1[λ streak-calculator] & L2[λ challenge-progress] & L3[λ badge-evaluator] & L4[λ insight-aggregator]
  L1 --> D1[(tp-streaks)]
  L2 & L3 --> D2[(tp-challenge)]
  L4 --> D3[(tp-insights)]
  INS -->|reads| D3
  ID & HAB & TRK & CH & NOT & BFF --> PG[(RDS PostgreSQL 18<br/>one database per service)]
```

## 2. Components

| Component | Responsibility | Store |
|---|---|---|
| **web** (SPA) | SvelteKit 3 / Svelte 5. Static files only; holds no token, only an HttpOnly session cookie and the CSRF cookie | — |
| **web-bff** | The browser's only backend: login (authorization code + PKCE), server-side token storage, CSRF, relays `/api/*` to services with the user's JWT | `bff_db` (Spring Session) |
| **identity-service** | OAuth 2.1 Authorization Server with its own email + password login page (the only sign-in method); org hierarchy Org → Business Unit → Account → Project; employees; scoped role grants; audit; erasure | `identity_db` |
| **habit-service** | Activity catalog, private habits, team goals | `habit_db` |
| **event-tracking-service** | Captures activity (transactional outbox), progress and streak reads | `tracking_db`, DynamoDB `tp-streaks` |
| **challenge-service** | Challenges, enrolment, leaderboards, badges | `challenge_db`, DynamoDB `tp-challenge` |
| **insight-service** | k-anonymous analytics (k = 5, complementary suppression), read-only over what `insight-aggregator` writes | DynamoDB `tp-insights` (no PostgreSQL) |
| **notification-service** | Inbox, preferences, reminders, milestone notifications, email (SES) | `notification_db` |
| **Lambdas** (4) | `streak-calculator`, `challenge-progress`, `badge-evaluator`, `insight-aggregator`: high-volume, event-driven aggregation into DynamoDB. Each writes only its own context's table | DynamoDB |
| **platform** | Shared starters (web, security, persistence, messaging, observability, Lambda, test). **Infrastructure only, never domain logic** | — |

Every service has the same internal shape (`api → application → domain`, `infrastructure` for adapters), enforced
by ArchUnit (Backend.md §10.2).

## 3. Key flows

### Sign-in (ADR-005)

```mermaid
sequenceDiagram
  participant B as Browser
  participant BFF as web-bff
  participant ID as identity-service
  B->>BFF: GET /bff/login
  BFF-->>B: 302 /auth/oauth2/authorize (PKCE, state)
  B->>ID: authorize → no session → /auth/login
  B->>ID: POST email + password (CSRF-protected, bcrypt, lockout 5 / 15 min)
  ID-->>B: 302 back to BFF with code
  B->>BFF: /bff/login/oauth2/code/teampulse?code=…
  BFF->>ID: exchange code + PKCE verifier (back channel)
  BFF-->>B: session cookie (HttpOnly, SameSite) — tokens stay in the BFF
```

### Activity → streaks, challenges, badges, insights (ADR-014 … ADR-018)

1. `POST /api/v1/activities` (through the BFF) writes the activity **and** an outbox row in one transaction.
2. The outbox relay publishes `ActivityLogged` to EventBridge. Every rule in `deployment/aws/events/routing.yaml`
   fans the event out to its consumer's SQS queue, and each queue has a DLQ.
3. The Lambdas update DynamoDB idempotently, using event-id markers. Services de-duplicate with `processed_message`.
4. Reads come from the context's own service, which reads its table. Analytics are suppressed below k = 5.

### Privacy (ADR-006)

Personal data is visible only to the person themselves. Team numbers need at least 5 contributors.
Leaderboards are opt-in. Insight participants are pseudonymised with an HMAC key. Erasure runs as a saga across
contexts (ADR-030).

## 4. Local vs AWS — same code, different wiring

The same images and configuration run in both places. Every setting defaults to the local value, and Terraform
injects the AWS values as environment variables and secrets.

| Concern | AWS | Local (`deployment/local`) |
|---|---|---|
| Front door, one origin | CloudFront + WAF → S3 and ALB | nginx **gateway** on `http://localhost:5173`, same routes, same CSP |
| Services | ECS Fargate (ARM64), Service Connect | Docker Compose containers, same images |
| PostgreSQL | RDS PostgreSQL 18, one DB + 2 users per service | `postgres:18-alpine`, same databases and users (`config/postgres-init.sql`) |
| Events | EventBridge → SQS (+DLQ) → services / Lambdas | **local event router** reads the same `routing.yaml`, delivers to ElasticMQ and runs the 4 Lambda handlers in-process |
| Scheduled ticks | EventBridge Scheduler | router ticks (`TP_TICK_SPEEDUP=15`: a 15-min tick fires every minute) |
| DynamoDB | DynamoDB on-demand | DynamoDB Local |
| Email | SES | Mailpit (`http://localhost:8025`) |
| Secrets | Secrets Manager (generated by `init-secrets.sh`) | development defaults in `application-local.yml` |
| Signing keys | JWK set in Secrets Manager | ephemeral key per start (sign in again after a restart) |
| Migrations | one ECS task per service before its rollout | at service start-up (`local` profile) |

## 5. Deployment model (AWS)

```mermaid
flowchart LR
  PR[Pull request] -->|ci.yml: path-filtered checks| M[main]
  M -->|ci.yml| IMG[ECR: image per service<br/>tag = commit SHA]
  M -->|ci.yml| JAR[S3: jar per Lambda<br/>lambdas/fn/SHA/]
  IMG & JAR --> R[release.yml<br/>env + SHA]
  R --> S0[secrets] --> S1[db-bootstrap task] --> S2[migration task per service] --> S3[terraform apply:<br/>services roll] --> S4[Lambda live aliases] --> S5[SPA to S3 + invalidate]
```

- **Hybrid compute.** Request/response services run on ECS. Event-driven aggregation runs on Lambda, behind SQS
  with partial-batch failure. Both are deployed by the same pipeline from the same commit.
- **Order.** Database first, then consumers before producers. Event schema changes are additive only
  (ADR-017), so old and new versions run side by side during the rollout.
- **Rollback.** An ECS deployment circuit breaker covers services. For Lambdas, point the `live` alias back. For
  the SPA, re-run the release with the previous SHA.

Step by step: [`aws-deployment.md`](aws-deployment.md). Network design: [`networking.md`](networking.md). Running locally: [`local-deployment.md`](local-deployment.md).
User workflows per role: [`user-workflows.md`](user-workflows.md). API reference, Swagger and Postman: [`api/README.md`](api/README.md).

## 6. Security summary

- **Auth.** OAuth 2.1 (code + PKCE) through the BFF; no tokens in the browser. RS256-signed JWTs. Services are
  resource servers. Service-to-service calls use client-credentials tokens, and `/internal/**` is only for
  service clients.
- **Authorisation.** Scoped RBAC: roles are granted at a hierarchy node and cover its subtree (ADR-004).
- **Edge.** WAF managed rules and rate limits. The ALB only accepts CloudFront, via a secret origin header.
  Strict CSP with no inline script.
- **Data.** TLS everywhere. KMS encryption at rest for RDS, DynamoDB, SQS, logs and secrets. Each service has its
  own database and a least-privilege `*_app` user (DML only) plus a `*_migrator` user (DDL).
- **Ops.** Runbooks in [`runbooks/`](runbooks/), one per alarm.
