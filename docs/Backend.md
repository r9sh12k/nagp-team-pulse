# TeamPulse — Backend Architecture & Phase-wise Implementation Plan

| | |
|---|---|
| **System** | TeamPulse: An Internal Wellness and Consistency Platform (Case Study 2) |
| **Business goal** | Help employees build healthy habits and compete in team challenges **without exposing personal data broadly across the organization** |
| **Scope of this doc** | Backend services, data, eventing, AWS infrastructure, security, delivery and operations |
| **Stack** | Java 25 · Spring Boot 4.1 · Spring Cloud 2025.1 · Spring Security 7.1 · Hibernate 7 · Liquibase · PostgreSQL 18 (Amazon RDS) · DynamoDB · EventBridge · SQS · Lambda · Docker · Amazon ECS on Fargate · Terraform · GitHub Actions |
| **Status / date** | Draft v1.0 for review · 25 Nov 2026 |
| **Companion files** | [`DECISIONS.md`](DECISIONS.md) — architecture decision records (ADR-001 … ADR-030) with trade-offs · [`backend-architecture.drawio`](backend-architecture.drawio) — 4 pages: AWS deployment, event flow, org hierarchy & RBAC, service internals & resilience |

---

## Contents

1. [Scope and alignment with the case study](#1-scope-and-alignment-with-the-case-study)
2. [Technology stack](#2-technology-stack)
3. [Architecture overview](#3-architecture-overview)
4. [Organization hierarchy, roles and privacy](#4-organization-hierarchy-roles-and-privacy)
5. [Service catalog](#5-service-catalog)
6. [Event catalog](#6-event-catalog)
7. [Data stores](#7-data-stores)
8. [API conventions and catalog](#8-api-conventions-and-catalog)
9. [Cross-cutting concerns](#9-cross-cutting-concerns)
10. [Repository and code structure](#10-repository-and-code-structure)
11. [Environments and delivery](#11-environments-and-delivery)
12. [Implementation plan — phases and testable chunks](#12-implementation-plan--phases-and-testable-chunks)
13. [Testing strategy](#13-testing-strategy)
14. [Production readiness checklist](#14-production-readiness-checklist)
15. [Non-functional requirements and SLOs](#15-non-functional-requirements-and-slos)
16. [Risks and mitigations](#16-risks-and-mitigations)
17. [Assumptions and open questions](#17-assumptions-and-open-questions)
18. [Glossary](#18-glossary)
19. [References](#19-references)

---

## 1. Scope and alignment with the case study

**In scope:** the six microservices from the case study, one browser-facing BFF, four event-driven Lambda functions, all AWS infrastructure, CI/CD, observability, security, data protection and runbooks.

**Out of scope (v1):** the SvelteKit frontend itself (its API needs are covered here), wearable/health-app integrations (the activity API accepts `source=INTEGRATION` so they can be added later), native mobile apps, multi-region active-active.

### 1.1 Traceability — case-study item → backend realisation → where

| Case-study item | Backend realisation | Phase / ADR |
|---|---|---|
| Identity Service — employee login and role-based access | `identity-service`: email + password login page, OAuth 2.1/OIDC provider (Spring Security Authorization Server), **Org → BU → Account → Project → Employee** hierarchy, scoped role grants | P1 · ADR-001/002/004/005 |
| Habit Service — team-shared and private goals | `habit-service`: private habits (owner-only), team goals scoped to a hierarchy node, curated activity catalog | P2 · ADR-006 |
| Challenge Service — team competitions, leaderboards, badge rules | `challenge-service` + `challenge-progress` and `badge-evaluator` Lambdas + `tp-challenge` DynamoDB table | P4 · ADR-003/020 |
| Event Tracking Service — activity completion and streak updates | `event-tracking-service` (RDS + transactional outbox) + `streak-calculator` Lambda + `tp-streaks` | P3 · ADR-016 |
| Insight Service — team and individual analytics | `insight-service` + `insight-aggregator` Lambda + `tp-insights`; aggregates only, k-anonymity | P5 · ADR-006 |
| Notification Service — reminders, challenge updates, milestone messages | `notification-service`: in-app inbox, email (SES), reminder scheduling | P6 · ADR-021/022 |
| SvelteKit dashboard with role-based navigation | `GET /bff/me` returns profile + grants so the SPA can build navigation | P1.7 |
| File-based routes (challenges, personal habits, analytics, admin) | Resource groups `/api/v1/challenges`, `/habits`, `/me/insights`, `/org`… (§8.2) | §8 |
| Reactive search/filter: activity type, challenge status, date range | Uniform filter parameters + cursor pagination on every list endpoint | P2.4, P4.1 · ADR-029 |
| Reusable components (leaderboard tables, progress rings/cards, trend charts) | Purpose-built read endpoints: `/me/progress`, `/challenges/{id}/leaderboard`, `/insights/.../trends` | P3.5, P4.4, P5.2–5.3 |
| S3 hosting + global low-latency distribution | S3 (private, Origin Access Control) behind **CloudFront** | P0.4 · ADR-009 |
| Separate VPC segments: public / application / data | 3 subnet tiers × 3 AZs, NACLs per tier, VPC endpoints | P0.4 |
| ALB in public subnets → backends in private subnets | ALB → `web-bff` and `identity-service` (`/auth/*`) in private app subnets | P0.4 · ADR-009 |
| ECS + Auto Scaling | ECS on Fargate, target-tracking (CPU, requests) + queue-backlog scaling | P0.4, P7.1 · ADR-008 |
| ECR private registry | Immutable tags (git SHA), scan on push, one image promoted dev → prod | P0.5 · ADR-028 |
| RDS (transactional) + DynamoDB (event-driven, high-throughput, aggregated analytics) | RDS PostgreSQL 18 Multi-AZ, one logical DB per service; one DynamoDB table per bounded context | ADR-011/014 |
| EventBridge + Lambda for event-driven automation | Custom bus `teampulse-bus`, SQS queue per consumer (+DLQ), 4 Lambdas, archive for replay | P3–P5 · ADR-015/018 |
| Secrets Manager + config separate from code/images | Secrets Manager (rotation) + task-definition env vars (ConfigMap equivalent) + Parameter Store | ADR-024 |
| IAM roles, least privilege per service | One task role per service, one execution role per function, no wildcards | P0.4 |
| Security Groups, NACLs, private subnets, HTTPS/TLS | SG chaining, NACLs, TLS 1.2+ everywhere (edge, ALB, RDS `verify-full`) | P0.4, P7.3 |
| CloudWatch: logs, metrics, dashboards, alerts on latency, API failures, auth issues, queue depth, restarts | Alarm catalog §9.3 (each named signal has an alarm + runbook) | P0.4, P7.5 · ADR-023 |
| End-to-end flow steps 1–9 | Sequence in §3.3 and draw.io page 2 (numbered ①–⑨) | §3.3 |
| Trade-offs (permission boundaries · central design tokens · private-network complexity) | Addressed explicitly in `DECISIONS.md` § "Case-study trade-offs" | DECISIONS.md |

### 1.2 Additions beyond the case study (and why)

| Addition | Why it is needed | ADR |
|---|---|---|
| `web-bff` (Spring Cloud Gateway Server Web MVC) | Spring Authorization Server does not issue refresh tokens to public (browser) clients and recommends a backend-for-frontend; the BFF keeps tokens out of the browser (HttpOnly session cookie) | ADR-005, ADR-009 |
| CloudFront + AWS WAF | S3 alone cannot give global low-latency HTTPS on a custom domain; WAF adds OWASP rules and rate limits; same origin for SPA + API removes CORS | ADR-009 |
| SQS between EventBridge and every consumer | Buffering, retries, DLQs, back-pressure — and the "queue depth" alarm the case study asks for | ADR-015 |
| Transactional outbox | Steps 3→4 ("stored in RDS" then "published to EventBridge") without losing events on partial failure | ADR-016 |
| EventBridge Scheduler | Time-based triggers: reminders (every 15 min) and challenge close-out (hourly) | ADR-021 |
| Amazon SES | Email channel for reminders and milestones | ADR-022 |
| ECS Service Connect | Service discovery and client-side load balancing for BFF → service calls | ADR-010 |

---

## 2. Technology stack

Versions checked on 25 Nov 2026. Pin exact patch versions in the parent POM; Renovate/Dependabot keeps them current.

| Concern | Choice | Version line | Notes |
|---|---|---|---|
| Language / JVM | Java (Eclipse Temurin on ECS, Amazon Corretto on Lambda) | **25 LTS** | Virtual threads no longer pin on `synchronized` (JEP 491, since JDK 24) |
| Application framework | Spring Boot | **4.1.x** | Spring Framework 7, Jakarta EE 11, Jackson 3. Move to 4.2 after GA + one patch |
| Cloud libraries | Spring Cloud | **2025.1.x (Oakwood)** | ≥ 2025.1.2 is required for Boot 4.1 |
| AWS integration | Spring Cloud AWS | **4.0.x** | `@SqsListener`, Secrets Manager, Parameter Store, SES, DynamoDB |
| AWS SDK | AWS SDK for Java v2 | 2.x | EventBridge `PutEvents`, Scheduler, DynamoDB enhanced client |
| Security | Spring Security **7.1** incl. the Authorization Server module | Boot BOM | Starter `spring-boot-starter-security-oauth2-authorization-server` |
| BFF / edge routing | Spring Cloud Gateway **Server Web MVC** | Spring Cloud BOM | `TokenRelay`, circuit-breaker, retry, rate-limit filters |
| Sessions | Spring Session JDBC | Boot BOM | BFF sessions + authorization-server login sessions |
| Persistence | Spring Data JPA + **Hibernate ORM 7** | Boot BOM | `ddl-auto=validate` everywhere |
| Migrations | **Liquibase** | Boot BOM | Formatted-SQL changesets; run as a pre-deploy task |
| Relational DB | **Amazon RDS for PostgreSQL 18** (Multi-AZ) | 18.x | Native `uuidv7()`, `pg_partman`, `pg_cron` |
| NoSQL | **Amazon DynamoDB** (on-demand, PITR) | — | Streaks, challenge progress, insights |
| Resilience | **Resilience4j** via Spring Cloud Circuit Breaker | Spring Cloud BOM | Circuit breaker, time limiter, retry, bulkhead, rate limiter |
| HTTP clients | Spring HTTP Service Clients (`@HttpExchange`) on `RestClient` | Boot | Declarative clients with Boot 4 auto-configuration |
| Observability | Micrometer + OpenTelemetry (OTLP) → AWS Distro for OpenTelemetry collector → CloudWatch / X-Ray | — | Structured JSON logs (Boot structured logging) |
| API documentation | springdoc-openapi (Boot 4 line), OpenAPI 3.1 | — | Spec committed; CI fails on breaking changes |
| Serverless | AWS Lambda **Java 25** managed runtime, **SnapStart**, Powertools for AWS Lambda (Java) | — | No Spring in Lambdas (cold start) |
| Containers | Docker multi-stage build, non-root, read-only root FS | — | |
| Orchestration | **Amazon ECS on Fargate** | — | Kubernetes not required — see ADR-008 |
| IaC | Terraform | ≥ 1.10 | S3 backend with native state locking |
| CI/CD | GitHub Actions with OIDC federation to AWS | — | No long-lived AWS keys |
| Build | Maven multi-module (wrapper) | 3.9.x | |
| Testing | JUnit Jupiter, AssertJ, Mockito, **Testcontainers 2.x** (`testcontainers-postgresql` …), DynamoDB Local, ElasticMQ, WireMock, Toxiproxy, ArchUnit, jqwik, JSON-Schema validation, Spring Cloud Contract, Gatling, OWASP ZAP | — | No dependency on LocalStack (ADR-027) |

> Starter artifact names follow Spring Boot 4's modular starters (`spring-boot-starter-webmvc`, `spring-boot-starter-liquibase`, `spring-boot-starter-security-oauth2-resource-server`, …). Confirm names on start.spring.io when generating each module.

---

## 3. Architecture overview

> Diagram: `backend-architecture.drawio` → page **1 · AWS Deployment**.

### 3.1 Principles

1. **Database per service.** No service reads another service's tables; integration happens via APIs or events.
2. **Synchronous only where a user is waiting and needs the answer now.** Everything else is an event.
3. **At-least-once everywhere, idempotent everywhere.** Every event has a UUIDv7 `eventId`; every consumer de-duplicates.
4. **Privacy by design.** Rules P1–P5 (§4.6) are enforced in the data model and the API layer, and covered by dedicated test suites.
5. **Defense in depth.** CloudFront + WAF → ALB (CloudFront-only) → BFF session → service JWT + method security → least-privilege DB user.
6. **One immutable artifact per service, promoted through environments.** All infrastructure as code.

### 3.2 Components

| Component | Kind | Owns (system of record) | Reached via |
|---|---|---|---|
| `web-bff` | ECS service | `bff_db` (sessions only) | ALB: `/api/*`, `/bff/*` |
| `identity-service` | ECS service | `identity_db` | ALB: `/auth/*` (login + OAuth endpoints); BFF: `/api/v1/me`, `/org/**`, `/employees/**`, `/role-assignments/**` |
| `habit-service` | ECS service | `habit_db` | BFF |
| `event-tracking-service` | ECS service | `tracking_db`; reads `tp-streaks` | BFF |
| `challenge-service` | ECS service | `challenge_db`; reads `tp-challenge` | BFF |
| `insight-service` | ECS service | reads `tp-insights` | BFF |
| `notification-service` | ECS service | `notification_db` | BFF |
| `streak-calculator` | Lambda (Event Tracking context) | `tp-streaks` | SQS |
| `challenge-progress` | Lambda (Challenge context) | `tp-challenge` | SQS |
| `badge-evaluator` | Lambda (Challenge context) | `tp-challenge` | SQS |
| `insight-aggregator` | Lambda (Insight context) | `tp-insights` | SQS |

Internal services are **not** registered on the ALB; the only public entry points are `web-bff` and the `/auth/*` routes of `identity-service`.

### 3.3 End-to-end flow (case-study steps ①–⑨)

> Diagram: page **2 · Event Flow**.

```mermaid
sequenceDiagram
  autonumber
  actor E as Employee (SvelteKit SPA)
  actor M as Manager (SvelteKit SPA)
  participant B as web-bff
  participant I as identity-service
  participant C as challenge-service
  participant T as event-tracking-service
  participant DB as tracking_db (RDS)
  participant EB as EventBridge teampulse-bus
  participant Q as SQS queue per consumer
  participant L as Lambdas
  participant D as DynamoDB
  participant IN as insight-service
  participant N as notification-service
  E->>B: Sign in (redirect)
  B->>I: OIDC code flow (BFF is a confidential client)
  I-->>B: Access token with grants + refresh token (kept server-side)
  E->>B: POST /api/v1/challenges/:id/enrollments
  B->>C: Relay with Bearer JWT
  E->>B: GET /api/v1/me/progress, /habits, /challenges/:id/leaderboard
  E->>B: POST /api/v1/activities (Idempotency-Key)
  B->>T: Relay
  T->>DB: INSERT activity_event + outbox row (one transaction)
  T-->>EB: Outbox relay PutEvents ActivityCompleted.v1
  EB->>Q: Rules fan out to streak, progress, badge, insight, notification queues
  Q->>L: Batches of up to 10 messages
  L->>D: Idempotent transactional writes (streaks, progress, badges, rollups)
  L-->>EB: StreakUpdated, ChallengeProgressUpdated, BadgeAwarded
  M->>B: GET /api/v1/insights/nodes/:id/trends
  B->>IN: Relay
  IN->>D: Read rollups, suppress groups smaller than k=5
  EB->>Q: Milestone events and Scheduler ticks
  Q->>N: Consume
  N-->>E: In-app inbox + email via SES
```

| Case-study step | Where it happens |
|---|---|
| ① Employee signs in and joins a wellness challenge | BFF ↔ Identity (OIDC) · `POST /challenges/{id}/enrollments` → `ChallengeJoined` |
| ② Frontend renders personal goals and team progress widgets | `GET /habits`, `GET /me/progress` (Event Tracking), `GET /challenges/{id}/leaderboard`, `GET /insights/team-goals/{id}/progress` |
| ③ Activity completion events captured by Event Tracking and stored in RDS | `POST /activities` → `activity_event` (partitioned) + `outbox` in one transaction |
| ④ Events published to EventBridge | Outbox relay → `PutEvents` (`ActivityCompleted.v1`) |
| ⑤ Lambda calculates streaks, updates badges, triggers challenge progress updates | `streak-calculator`, `badge-evaluator`, `challenge-progress` |
| ⑥ Analytics stored in DynamoDB and aggregated for team-level reporting | `insight-aggregator` → `tp-insights` rollups Project → Account → BU → Org |
| ⑦ Managers view only aggregated trends | `insight-service` scope check + k-anonymity; no endpoint returns another person's rows |
| ⑧ Notification Service sends reminders and milestone messages | Milestone events + 15-minute Scheduler tick → in-app + SES |
| ⑨ CloudWatch collects logs, metrics and operational events from ECS and Lambda | ADOT sidecar (ECS) + Powertools (Lambda) → CloudWatch Logs/Metrics/X-Ray; ECS task state changes → alarms |

---

## 4. Organization hierarchy, roles and privacy

> Diagram: page **3 · Org Hierarchy & RBAC**.

### 4.1 The hierarchy

```
Organization                      e.g. "Acme Group"
 └── Business Unit (BU)           e.g. "Digital Engineering"
      └── Account                 e.g. "Contoso" (a client account)
           └── Project            e.g. "TeamPulse"
                └── Employees     via membership (one active primary = "home" node)

Role assignment = (employee, access role, scope node). Scope covers the node and its whole subtree.
```

**"Role" has two meanings and both are modelled:**

- **Project role** — the employee's designation on a project (`DEVELOPER`, `QA`, `PM`, `DELIVERY_MANAGER` …). Stored on the membership. Informational, never used directly for access.
- **Access role** — an RBAC role (`TEAM_LEAD`, `MANAGER`, …) granted *at a node*. Optionally **derived** from project roles by rules (e.g. `DELIVERY_MANAGER` on an Account ⇒ `MANAGER@Account`), flagged `source=DERIVED` and audited.

**Invariants**

| # | Invariant | Enforced by |
|---|---|---|
| I1 | Fixed levels ORG → BU → ACCOUNT → PROJECT; a node's parent must be exactly one level up | DB: composite FK `(parent_id, parent_type)` + `CHECK` (below) |
| I2 | Codes unique among siblings; IDs immutable (UUIDv7) | DB: `UNIQUE NULLS NOT DISTINCT (parent_id, code)` |
| I3 | Materialized path `/{orgId}/{buId}/{accountId}/{projectId}` always consistent | Domain service; subtree rewrite in one transaction on move; nightly integrity check |
| I4 | A node with active children or members can only be archived with explicit cascade | Domain service + API test |
| I5 | Exactly one active primary membership per employee (usually a Project; bench staff may be homed at Account or BU) | DB: partial unique index |
| I6 | Memberships are effective-dated; moves close the old row and open a new one | Domain service |
| I7 | Role grants reference a node, can expire, are never self-granted, and every change is audited | DB `CHECK` + audit log |
| I8 | Every row carries `org_id` (tenant discriminator) | Hibernate `@TenantId` + ArchUnit rule |

### 4.2 Data model (`identity_db`)

```mermaid
erDiagram
  ORG_NODE ||--o{ ORG_NODE : "parent of"
  ORG_NODE ||--o| BUSINESS_UNIT : "details"
  ORG_NODE ||--o| ACCOUNT : "details"
  ORG_NODE ||--o| PROJECT : "details"
  EMPLOYEE ||--o{ NODE_MEMBERSHIP : "has"
  ORG_NODE ||--o{ NODE_MEMBERSHIP : "is home of"
  EMPLOYEE ||--o{ ROLE_ASSIGNMENT : "is granted"
  ROLE ||--o{ ROLE_ASSIGNMENT : "granted as"
  ORG_NODE ||--o{ ROLE_ASSIGNMENT : "scopes"
  ORG_NODE {
    uuid id PK
    uuid org_id
    string node_type "ORG, BU, ACCOUNT, PROJECT"
    uuid parent_id FK
    string parent_type
    string code
    string name
    string path "/org/bu/account/project"
    string status "ACTIVE, ARCHIVED"
    bigint version
  }
  EMPLOYEE {
    uuid id PK
    uuid org_id
    string employee_no
    string email
    string display_name
    string timezone "IANA zone"
    string status "ACTIVE, LEAVER"
  }
  NODE_MEMBERSHIP {
    uuid id PK
    uuid employee_id FK
    uuid node_id FK
    boolean is_primary
    string project_role
    date valid_from
    date valid_to
  }
  ROLE {
    string code PK
    string allowed_scope_types
  }
  ROLE_ASSIGNMENT {
    uuid id PK
    uuid employee_id FK
    string role_code FK
    uuid scope_node_id FK
    string source "MANUAL, DERIVED"
    uuid granted_by
    timestamptz expires_at
    timestamptz revoked_at
  }
```

`org_node` is a supertype ("class table inheritance"): `business_unit`, `account` and `project` share its primary key and hold level-specific attributes (cost centre, client name, start/end dates). Memberships and role grants reference `org_node`, so every reference has a real foreign key. Hibernate mapping: `@Inheritance(strategy = JOINED)`.

```sql
--liquibase formatted sql
--changeset identity:001-org-node
CREATE TABLE org_node (
  id          uuid PRIMARY KEY,
  org_id      uuid        NOT NULL,
  node_type   varchar(10) NOT NULL CHECK (node_type IN ('ORG','BU','ACCOUNT','PROJECT')),
  parent_id   uuid,
  parent_type varchar(10),
  code        varchar(40)  NOT NULL,
  name        varchar(200) NOT NULL,
  path        text         NOT NULL,
  status      varchar(10)  NOT NULL DEFAULT 'ACTIVE',
  version     bigint       NOT NULL DEFAULT 0,
  created_at  timestamptz  NOT NULL DEFAULT now(),
  updated_at  timestamptz  NOT NULL DEFAULT now(),
  CONSTRAINT uq_org_node_id_type UNIQUE (id, node_type),
  CONSTRAINT fk_org_node_parent  FOREIGN KEY (parent_id, parent_type) REFERENCES org_node (id, node_type),
  CONSTRAINT ck_org_node_level CHECK (
       (node_type = 'ORG'     AND parent_id IS NULL AND parent_type IS NULL)
    OR (node_type = 'BU'      AND parent_type = 'ORG')
    OR (node_type = 'ACCOUNT' AND parent_type = 'BU')
    OR (node_type = 'PROJECT' AND parent_type = 'ACCOUNT')),
  CONSTRAINT uq_org_node_sibling_code UNIQUE NULLS NOT DISTINCT (parent_id, code)
);
CREATE INDEX ix_org_node_path ON org_node (path text_pattern_ops);
--rollback DROP TABLE org_node;

--changeset identity:002-membership-and-grants
CREATE UNIQUE INDEX uq_membership_one_active_primary
  ON node_membership (employee_id) WHERE is_primary AND valid_to IS NULL;
ALTER TABLE role_assignment
  ADD CONSTRAINT ck_no_self_grant CHECK (granted_by IS NULL OR granted_by <> employee_id);
CREATE UNIQUE INDEX uq_role_assignment_active
  ON role_assignment (employee_id, role_code, scope_node_id) WHERE revoked_at IS NULL;
```

Other `identity_db` tables: `grant_derivation_rule`, `audit_event`, `outbox`, `employee_import_job`, the Authorization Server tables (`oauth2_registered_client`, `oauth2_authorization`, `oauth2_authorization_consent`) and `spring_session*`.

### 4.3 Access roles and permissions

`EMPLOYEE` is implicit for every active employee. Other roles are granted at a node.

| Capability | EMPLOYEE (self) | TEAM_LEAD @Project | MANAGER @Project/Account/BU | WELLNESS_ADMIN @BU/Org | ORG_ADMIN @Org | SUPPORT_OPS @Org |
|---|:-:|:-:|:-:|:-:|:-:|:-:|
| Own habits, activities, streaks, badges, insights, notifications | ✅ | ✅ self | ✅ self | ✅ self | ✅ self | ✅ self |
| Join challenges and team goals in own home subtree | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Create team goals for a node | — | ✅ project | ✅ subtree | ✅ scope | — | — |
| Create / publish / cancel challenges | — | ✅ project | ✅ subtree | ✅ scope | — | — |
| View aggregated trends (k ≥ 5) for a node | — | ✅ project | ✅ subtree | ✅ scope | — | — |
| View **another person's** wellness data | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |
| Manage activity catalog and badge definitions | — | — | — | ✅ | — | — |
| Manage hierarchy, employees, role grants | — | — | — | — | ✅ | — |
| Ops tooling: DLQ redrive, replay, feature flags | — | — | — | — | — | ✅ (no business data) |

`ORG_ADMIN` has no insight access by default (separation of duties). Permissions are a static, versioned mapping in `tp-starter-security` (role → permissions), so every service evaluates them identically.

### 4.4 Access token (issued by `identity-service`, used only between BFF and services)

```json
{
  "iss": "https://teampulse.example.com/auth",
  "aud": ["teampulse-api"],
  "sub": "0193a3b2-6f1e-7c2a-9d55-2b8c1f0e9a11",
  "org": "0193a3b2-1111-7000-8000-000000000001",
  "home": "/0193…0001/0193…b001/0193…a001/0193…p001",
  "grants": ["TEAM_LEAD:/0193…0001/0193…b001/0193…a001/0193…p001",
             "MANAGER:/0193…0001/0193…b002"],
  "tz": "Asia/Kolkata",
  "iat": 1795000000, "exp": 1795000600, "jti": "…"
}
```

Access tokens live 10 minutes; the BFF refreshes them transparently. Grant changes therefore reach every service within ≤ 10 minutes without any synchronous authorization call.

### 4.5 Scope evaluation (shared library, identical in every service)

```java
public record Grant(Role role, String path) {
    /** A grant covers its own node and every descendant (segment-boundary prefix match). */
    public boolean covers(String targetPath) {
        return targetPath.equals(path) || targetPath.startsWith(path + "/");
    }
}

// Usage in a controller:
@PreAuthorize("@authz.can(T(com.teampulse.security.Permission).INSIGHT_VIEW_AGGREGATES, #nodeId)")
@GetMapping("/api/v1/insights/nodes/{nodeId}/trends")
TrendResponse trends(@PathVariable UUID nodeId, @Valid TrendQuery query) { … }
```

`@authz` resolves the target node's **current** path from the service's local node directory (projected from `OrgNode*` events), then checks `grants.any(g -> g.permits(permission) && g.covers(path))`.

### 4.6 Privacy rules (non-negotiable, each has a test suite)

| Rule | Statement | Enforcement |
|---|---|---|
| **P1** Owner-only personal data | Habits, activities, streaks, badges, personal insights and notifications are visible only to the data subject | `/me/**` endpoints derive the subject from the token, never from a parameter; foreign IDs return **404** (no existence leak) |
| **P2** k-anonymity for any shared number | Any figure derived from other people's data (team goal totals, team leaderboards, node trends) needs **≥ k distinct contributors** (k = 5, configurable per org); otherwise `suppressed: true` | `insight-service` and `challenge-service` read models carry participant counts; complementary suppression for child breakdowns |
| **P3** Opt-in individual leaderboards | Individuals appear only if they opted in, under an alias they chose | Sparse DynamoDB index — non-opted-in users are physically absent from the index |
| **P4** Sensitive activity types stay personal | Types flagged `sensitive` (catalog-controlled) never enter team aggregates or leaderboards | Filter in `insight-aggregator` / `challenge-progress`; challenges cannot reference sensitive types |
| **P5** No per-person rows for managers/admins | No endpoint returns lists of other employees' wellness records | API design review + automated authorization-matrix tests |

Data minimisation: no free-text health notes; logs never contain activity payloads; employee IDs in shared aggregates are HMAC-hashed participant markers only.

---

## 5. Service catalog

Each service follows the same internal structure (§10.2) and shares the platform starters. "Sync deps" lists the only synchronous calls a service makes; every one is protected by the resilience policy in §9.2.

### 5.1 `web-bff` — browser-facing backend-for-frontend

| | |
|---|---|
| **Responsibility** | OIDC login/logout as a confidential client; HttpOnly session cookie (`__Host-tp_session`, `Secure`, `SameSite=Strict`); CSRF (cookie-to-header); relays `/api/**` to services with `Authorization: Bearer <access token>` (`TokenRelay`) and strips the cookie; per-user rate limits; per-route timeouts, retries (GET only) and circuit breakers with Problem Details fallbacks; blocks `/internal/**` |
| **Owns** | `bff_db` — Spring Session tables only (no business data) |
| **APIs** | `GET /bff/login`, `POST /bff/logout`, `GET /bff/me` (profile, grants, CSRF token), `/api/**` relay |
| **Sync deps** | `identity-service` token endpoint (refresh), all services (relay) |
| **Scale** | Stateless apart from the session store; min 3 tasks |

### 5.2 `identity-service` — identity, organization hierarchy, access

| | |
|---|---|
| **Responsibility** | Email + password login on its own page (bcrypt, lockout after 5 failures; only provisioned employees can sign in, never auto-created); OAuth 2.1/OIDC provider for the BFF (authorization code + PKCE + refresh-token rotation) and for services (client credentials); token customizer adds `org`, `home`, `grants`, `tz`; org hierarchy; employees and memberships; HRIS CSV import (idempotent upsert); role grants and derivation rules; audit log; offboarding erasure coordinator |
| **Owns** | `identity_db` |
| **APIs** | `/auth/**` (authorize, token, JWKS, discovery, logout, login pages) · `/api/v1/me` · `/api/v1/org/**` · `/api/v1/employees/**` · `/api/v1/roles` · `/api/v1/role-assignments/**` · `/api/v1/audit-events` · `/internal/v1/org/nodes/{id}` |
| **Publishes** | `OrgNodeCreated/Updated/Moved/Archived`, `EmployeeOnboarded/Updated/Moved/Offboarded`, `RoleGrantsChanged` |
| **Consumes** | `ErasureCompleted` (from every service) |
| **Sync deps** | Secrets Manager (signing keys) |

### 5.3 `habit-service` — goals

| | |
|---|---|
| **Responsibility** | Activity type catalog (code, unit, bounds, `sensitive` flag); private habits (target, period DAILY/WEEKLY, schedule, reminder time); team goals scoped to a node with opt-in participation; search and filters |
| **Owns** | `habit_db` |
| **APIs** | `/api/v1/activity-types/**`, `/api/v1/habits/**`, `/api/v1/team-goals/**`, `/internal/v1/habits/{id}` |
| **Publishes** | `HabitCreated/Updated/Archived`, `TeamGoalCreated/Updated/Archived`, `ActivityTypeChanged` |
| **Consumes** | `EmployeeOffboarded` (erasure), `OrgNodeArchived` (close team goals) |
| **Sync deps** | None |

### 5.4 `event-tracking-service` — activity capture and personal progress

| | |
|---|---|
| **Responsibility** | Activity logging with idempotency keys; validation against a local habit projection; monthly-partitioned `activity_event`; transactional outbox; retraction within 24 h; personal progress and streak read APIs |
| **Owns** | `tracking_db`; reads `tp-streaks` (written by `streak-calculator`, same bounded context) |
| **APIs** | `POST /api/v1/activities`, `DELETE /api/v1/activities/{id}`, `GET /api/v1/me/activities`, `GET /api/v1/me/streaks`, `GET /api/v1/me/progress` |
| **Publishes** | `ActivityCompleted`, `ActivityRetracted` |
| **Consumes** | `Habit*`, `TeamGoal*`, `ActivityTypeChanged` (→ `habit_ref` projection), `EmployeeOffboarded` |
| **Sync deps** | `habit-service` `/internal/v1/habits/{id}` **only on projection miss** (circuit breaker + cache) |

### 5.5 `challenge-service` — competitions, leaderboards, badges

| | |
|---|---|
| **Responsibility** | Challenge lifecycle (DRAFT → PUBLISHED → ACTIVE → COMPLETED / CANCELLED) with scope, team level, metric, daily cap and window; enrollment with team snapshot, alias and leaderboard opt-in; badge definitions and rules; leaderboards and "my badges" from `tp-challenge`; close-out and final results |
| **Owns** | `challenge_db`; reads `tp-challenge` (written by `challenge-progress` / `badge-evaluator`) |
| **APIs** | `/api/v1/challenges/**`, `/api/v1/challenges/{id}/enrollments/**`, `/api/v1/challenges/{id}/leaderboard`, `/api/v1/me/badges`, `/api/v1/badge-definitions/**` |
| **Publishes** | `ChallengePublished/Updated/Cancelled/Completed`, `ChallengeJoined/Left`, `BadgeRulesPublished` |
| **Consumes** | `OrgNode*` (node directory), `ActivityTypeChanged`, `EmployeeOffboarded`, hourly Scheduler tick |
| **Sync deps** | None (scope checks use token grants + local node directory) |

### 5.6 `insight-service` — analytics read API

| | |
|---|---|
| **Responsibility** | Personal trends (owner-only); node trends and child breakdowns for authorised roles with k-anonymity and complementary suppression; team-goal progress (k-anonymous); daily reconciliation against `tracking_db` counts (via a read-only reporting endpoint) |
| **Owns** | Reads `tp-insights` (written by `insight-aggregator`) |
| **APIs** | `/api/v1/me/insights/trends`, `/api/v1/insights/nodes/{id}/trends`, `/api/v1/insights/nodes/{id}/children`, `/api/v1/insights/team-goals/{id}/progress` |
| **Publishes / consumes** | None (pure read side) |
| **Sync deps** | None |

### 5.7 `notification-service` — reminders and milestones

| | |
|---|---|
| **Responsibility** | Recipient projection (name, email, timezone, home path); preferences (channels, quiet hours); in-app inbox; templates (i18n-ready); milestone messages; reminders on a 15-minute tick with "skip if already done today"; email via SES with bounce/complaint suppression; optional Microsoft Teams webhook behind a feature flag |
| **Owns** | `notification_db` |
| **APIs** | `/api/v1/me/notifications/**`, `/api/v1/me/notification-preferences` |
| **Consumes** | `Employee*`, `Habit*` (reminder schedules), `ActivityCompleted` (done-today markers), `StreakMilestoneReached`, `BadgeAwarded`, `ChallengePublished/Completed`, `ChallengeProgressUpdated` (50 % / 100 %), Scheduler tick |
| **Sync deps** | SES, Teams webhook (circuit breaker + rate limiter + SSRF filter) |

### 5.8 Lambda functions

| Function | Trigger (SQS) | Writes | Emits | Key logic |
|---|---|---|---|---|
| `streak-calculator` | `ActivityCompleted`, `ActivityRetracted`, `HabitUpdated`, `EmployeeOffboarded` | `tp-streaks` | `StreakUpdated`, `StreakMilestoneReached` (3/7/14/30/60/100) | Idempotent day-sum update, then **recompute** the streak from day items (robust to duplicates, out-of-order and retractions); timezone-aware periods |
| `challenge-progress` | `ActivityCompleted/Retracted`, `Challenge*`, `ChallengeJoined/Left`, `EmployeeOffboarded` | `tp-challenge` | `ChallengeProgressUpdated` | Projection of challenges/enrollments; transactional idempotent increments (individual + team); daily cap; per-capita team score |
| `badge-evaluator` | `StreakUpdated`, `ChallengeProgressUpdated`, `ChallengeCompleted`, `ActivityCompleted`, `BadgeRulesPublished`, `EmployeeOffboarded` | `tp-challenge` | `BadgeAwarded` | Rule engine over versioned rule snapshot; conditional put = award exactly once |
| `insight-aggregator` | `ActivityCompleted/Retracted`, `StreakUpdated`, `BadgeAwarded`, `OrgNode*`, `TeamGoal*`, `EmployeeOffboarded` | `tp-insights` | — | Personal daily items + rollups for each ancestor in the event's org-path snapshot; distinct-participant counters per day/week/month; excludes sensitive types |

---

## 6. Event catalog

### 6.1 Envelope

EventBridge `source` = `teampulse.<context>` (e.g. `teampulse.tracking`), `detail-type` = `<EventName>.v<major>` (e.g. `ActivityCompleted.v1`). The `detail` is our envelope:

```json
{
  "eventId": "0193b1c2-8d4e-7f10-a2b3-c4d5e6f70809",
  "type": "ActivityCompleted",
  "version": 1,
  "occurredAt": "2026-11-25T08:15:30Z",
  "orgId": "0193a3b2-1111-7000-8000-000000000001",
  "producer": "event-tracking-service@1.4.2",
  "traceparent": "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
  "data": {
    "activityId": "0193b1c2-…",
    "employeeId": "0193a3b2-…",
    "habitId": "0193a9f0-…",
    "activityType": "STEPS",
    "sensitive": false,
    "quantity": 8200,
    "unit": "STEPS",
    "localDate": "2026-11-25",
    "timezone": "Asia/Kolkata",
    "orgPath": "/0193…0001/0193…b001/0193…a001/0193…p001",
    "habitTarget": { "value": 8000, "period": "DAILY" }
  }
}
```

Rules: **additive changes only** within a major version; breaking changes publish `.v2` in parallel until consumers migrate. JSON Schemas live in `platform/tp-event-contracts`; producers validate in tests, consumers test against generated samples. Events carry an **org-path snapshot** so historical aggregates do not shift when people move teams.

### 6.2 Events

| Event | Producer | Consumers |
|---|---|---|
| `OrgNodeCreated/Updated/Moved/Archived` | identity | challenge-service, insight-aggregator, habit-service (archive) |
| `EmployeeOnboarded/Updated/Moved` | identity | notification-service |
| `EmployeeOffboarded` | identity | every service and Lambda (erasure) |
| `RoleGrantsChanged` | identity | audit only (tokens carry grants) |
| `ErasureCompleted` | every service | identity (erasure tracker) |
| `HabitCreated/Updated/Archived`, `TeamGoalCreated/Updated/Archived` | habit | event-tracking, notification, insight-aggregator (team goals), streak-calculator (target changes) |
| `ActivityTypeChanged` | habit | event-tracking, challenge-service |
| `ActivityCompleted`, `ActivityRetracted` | event-tracking | streak-calculator, challenge-progress, badge-evaluator, insight-aggregator, notification |
| `StreakUpdated`, `StreakMilestoneReached` | streak-calculator | badge-evaluator, insight-aggregator, notification |
| `ChallengePublished/Updated/Cancelled/Completed` | challenge-service | challenge-progress, badge-evaluator (completed), notification |
| `ChallengeJoined/Left` | challenge-service | challenge-progress |
| `BadgeRulesPublished` | challenge-service | badge-evaluator |
| `ChallengeProgressUpdated` | challenge-progress | badge-evaluator, notification |
| `BadgeAwarded` | badge-evaluator | notification, insight-aggregator |

### 6.3 Routing

One SQS queue (+ DLQ) **per consumer**, subscribed to the event types it needs through EventBridge rules. Rules are declared once in `deployment/aws/events/routing.yaml`; Terraform reads it (`yamldecode`) and the local dev router reads the same file, so local and cloud routing cannot drift.

```yaml
# deployment/aws/events/routing.yaml (excerpt)
consumers:
  streak-calculator:
    events: [ActivityCompleted.v1, ActivityRetracted.v1, HabitUpdated.v1, EmployeeOffboarded.v1]
    maxReceiveCount: 5
  notification-service:
    events: [EmployeeOnboarded.v1, EmployeeUpdated.v1, EmployeeOffboarded.v1, HabitCreated.v1,
             HabitUpdated.v1, ActivityCompleted.v1, StreakMilestoneReached.v1, BadgeAwarded.v1,
             ChallengePublished.v1, ChallengeCompleted.v1, ChallengeProgressUpdated.v1]
    maxReceiveCount: 5
```

---

## 7. Data stores

### 7.1 PostgreSQL (RDS for PostgreSQL 18, Multi-AZ, one logical database per service)

Each service has two DB users: `<svc>_migrator` (DDL, used only by the migration task) and `<svc>_app` (DML on its own schema only). Connections use TLS with `sslmode=verify-full`.

| Database | Key tables | Notes |
|---|---|---|
| `identity_db` | `org_node`, `business_unit`, `account`, `project`, `employee`, `node_membership`, `role`, `role_assignment`, `grant_derivation_rule`, `audit_event`, `employee_import_job`, `oauth2_*`, `spring_session*`, `outbox` | Audit retained 2 years |
| `habit_db` | `activity_type`, `habit`, `team_goal`, `team_goal_participant`, `outbox`, `processed_message` | |
| `tracking_db` | `activity_event` (**partitioned monthly** by `local_date`, `pg_partman`), `habit_ref` (projection), `idempotency_key`, `outbox`, `processed_message` | Partitions older than 13 months are dropped |
| `challenge_db` | `challenge`, `challenge_activity_type`, `enrollment`, `badge_definition`, `badge_rule_version`, `challenge_result`, `node_ref` (projection), `outbox`, `processed_message` | |
| `notification_db` | `recipient`, `notification_preference`, `reminder_schedule`, `completion_marker`, `notification`, `dispatch_job`, `email_suppression`, `processed_message` | Inbox retained 90 days |
| `bff_db` | `spring_session`, `spring_session_attributes` | Sessions only |

Shared table shapes (from `tp-starter-persistence` / `tp-starter-messaging`):

```sql
CREATE TABLE outbox (
  id              uuid PRIMARY KEY,           -- = eventId (UUIDv7)
  event_type      varchar(100) NOT NULL,      -- e.g. ActivityCompleted.v1
  aggregate_id    uuid         NOT NULL,
  payload         jsonb        NOT NULL,      -- full envelope
  occurred_at     timestamptz  NOT NULL,
  published_at    timestamptz,
  attempts        int          NOT NULL DEFAULT 0,
  next_attempt_at timestamptz  NOT NULL DEFAULT now(),
  last_error      text
);
CREATE INDEX ix_outbox_pending ON outbox (next_attempt_at) WHERE published_at IS NULL;

CREATE TABLE processed_message (               -- consumer-side de-duplication
  event_id     uuid        NOT NULL,
  consumer     varchar(60) NOT NULL,
  processed_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (event_id, consumer)
);
```

### 7.2 DynamoDB (on-demand, PITR, KMS CMK, deletion protection, TTL on markers)

One table per bounded context (single-table design inside the context). Item keys:

**`tp-streaks`** (Event Tracking context)

| Item | PK | SK | Attributes |
|---|---|---|---|
| Day sum | `EMP#<emp>` | `DAY#<habit>#<yyyy-mm-dd>` | `sum`, `target`, `met`, TTL 400 d |
| Streak | `EMP#<emp>` | `STREAK#<habit>` | `current`, `longest`, `lastMetPeriod`, `version` |
| Idempotency marker | `EVT#<eventId>` | `STREAK` | TTL 35 d |

Access patterns: progress ring for today → `BatchGetItem` of day items; streak list → `Query PK=EMP#… begins_with STREAK#`; recompute → `Query` day items for one habit, newest first.

**`tp-challenge`** (Challenge context)

| Item | PK | SK | Notes |
|---|---|---|---|
| Challenge projection | `CH#<cid>` | `META` | rules, window, metric, cap, team level, status |
| Enrollment projection | `EMP#<emp>` | `ENROLL#<cid>` | team node, alias, opt-in, window |
| Individual progress | `CHP#<cid>#<emp>` | `TOTAL` | `points`; GSI1 attributes set **only if opted in** (sparse) |
| Team progress | `CHT#<cid>` | `TEAM#<node>` | `points`, `members`, `activeMembers` |
| Daily cap | `CHD#<cid>#<emp>` | `DAY#<date>` | `points`, TTL |
| Awarded badge | `EMP#<emp>` | `BADGE#<code>` | `awardedAt`, `ruleVersion` |
| Rule snapshot | `RULES#<org>` | `BADGE#<code>` | from `BadgeRulesPublished` |
| Idempotency marker | `EVT#<eventId>` | `<consumer>#<cid>` | TTL 35 d |

GSI1 (individual boards): `GSI1PK = CH#<cid>#IND`, `GSI1SK = points` → top-N by `Query … ScanIndexForward=false`. Team boards: `Query PK=CHT#<cid>` and sort in memory (teams per challenge are in the hundreds).

**`tp-insights`** (Insight context)

| Item | PK | SK | Notes |
|---|---|---|---|
| Node directory | `NODE#<node>` | `META` | current path, name, type, status |
| Node rollup | `NODE#<node>` | `D#<date>#T#<type>` (also `W#…`, `M#…`) | `sum`, `events`, `participants` |
| Participant marker | `NODE#<node>#D#<date>` (and `W#`, `M#`) | `P#<hmac(emp)>` | TTL; drives distinct-participant counts |
| Personal daily | `EMP#<emp>` | `D#<date>#T#<type>` | owner-only; includes sensitive types |
| Team-goal rollup | `GOAL#<goal>` | `D#<date>` | `sum`, `participants` |
| Idempotency marker | `EVT#<eventId>` | `AGG` | TTL 35 d |

### 7.3 Retention and erasure

| Data | Retention | Mechanism |
|---|---|---|
| Raw activity events (`activity_event`) | 13 months | Drop monthly partitions (`pg_partman`) |
| Personal DynamoDB items | 13 months | TTL |
| Node / team aggregates (no personal data) | 3 years | TTL |
| Notifications | 90 days | Nightly purge |
| Audit events | 2 years | Partition drop |
| EventBridge archive | 35 days | Archive retention (operational replay only) |
| Logs | 30 days app · 1 year security/audit | Log-group retention |
| Leaver's personal data | Erased within 30 days of `EmployeeOffboarded` | Erasure saga (§9.7) |

---

## 8. API conventions and catalog

### 8.1 Conventions

- **Base path** `/api/v1`; resource-oriented nouns; JSON camelCase; timestamps ISO-8601 UTC; local dates `yyyy-MM-dd` with an explicit IANA `timezone`.
- **Errors:** RFC 9457 Problem Details (`type`, `title`, `status`, `detail`, `instance`, `traceId`, `errors[]` for field errors).
- **Lists:** cursor pagination `?limit=20&cursor=…` → `{ "items": [...], "nextCursor": "…" }`; stable sort (`createdAt desc, id desc`); `limit` ≤ 100.
- **Filters (reactive UI):** repeatable `activityType`, `status`; date range `from`/`to` (inclusive, ≤ 366 days); free text `q` (≥ 2 chars). Invalid filters → 400, never ignored.
- **Idempotency:** `Idempotency-Key` header **required** on creating POSTs (`/activities`, `/enrollments`); same key + same body within 24 h → original response; same key + different body → 422.
- **Concurrency:** `ETag` = entity version; `If-Match` required on PUT/PATCH; mismatch → 412.
- **Privacy:** resources the caller must not know about → **404**; known-but-forbidden admin operations → 403.
- **Rate limits:** 429 + `Retry-After`.
- **Versioning:** major version in the path; OpenAPI diff in CI blocks breaking changes inside v1.
- **Internal APIs:** `/internal/v1/**` are never routed by the BFF and require a client-credentials token with an `internal:*` scope.

### 8.2 Catalog (v1)

| Service | Method & path | Purpose | Who |
|---|---|---|---|
| web-bff | `GET /bff/login` · `POST /bff/logout` · `GET /bff/me` | Session lifecycle; profile + grants for role-based navigation | any |
| identity | `GET /api/v1/me` | Profile, home node, grants | self |
| identity | `GET /api/v1/org/tree?rootId&depth` · `GET /api/v1/org/nodes/{id}` | Browse hierarchy | authenticated |
| identity | `POST /api/v1/org/nodes` · `PATCH /api/v1/org/nodes/{id}` · `POST /api/v1/org/nodes/{id}/move` · `POST /api/v1/org/nodes/{id}/archive` | Manage BU / Account / Project | ORG_ADMIN |
| identity | `GET/POST /api/v1/employees` · `GET/PATCH /api/v1/employees/{id}` · `PUT /api/v1/employees/{id}/primary-membership` | Employees and home node | ORG_ADMIN |
| identity | `POST /api/v1/employee-imports` · `GET /api/v1/employee-imports/{jobId}` | HRIS CSV import (async) | ORG_ADMIN |
| identity | `GET /api/v1/roles` · `GET/POST /api/v1/role-assignments` · `DELETE /api/v1/role-assignments/{id}` | Grants | ORG_ADMIN |
| identity | `GET /api/v1/audit-events?from&to&actor` | Audit trail | ORG_ADMIN |
| habit | `GET /api/v1/activity-types` · `PUT /api/v1/activity-types/{code}` | Catalog | all · WELLNESS_ADMIN |
| habit | `GET /api/v1/habits?activityType&status&from&to&cursor` · `POST /api/v1/habits` · `GET/PATCH/DELETE /api/v1/habits/{id}` | Private habits | self |
| habit | `GET /api/v1/team-goals?nodeId&status` · `POST /api/v1/team-goals` · `POST/DELETE /api/v1/team-goals/{id}/participants/me` | Team goals | members · TEAM_LEAD/MANAGER |
| event-tracking | `POST /api/v1/activities` · `DELETE /api/v1/activities/{id}` · `GET /api/v1/me/activities?from&to&activityType&cursor` | Capture and history | self |
| event-tracking | `GET /api/v1/me/streaks` · `GET /api/v1/me/progress?date` | Streaks; progress rings/cards | self |
| challenge | `GET /api/v1/challenges?status&activityType&from&to&view=eligible\|managed&cursor` | List / filter | all |
| challenge | `POST /api/v1/challenges` · `PATCH /api/v1/challenges/{id}` · `POST /api/v1/challenges/{id}/publish` · `POST /api/v1/challenges/{id}/cancel` | Lifecycle | TEAM_LEAD/MANAGER/WELLNESS_ADMIN in scope |
| challenge | `POST /api/v1/challenges/{id}/enrollments` · `PATCH/DELETE /api/v1/challenges/{id}/enrollments/me` | Join / alias / opt-in / leave | eligible employees |
| challenge | `GET /api/v1/challenges/{id}/leaderboard?type=team\|individual&limit` · `GET /api/v1/challenges/{id}/progress/me` | Leaderboard tables; my progress | participants |
| challenge | `GET /api/v1/me/badges` · `GET/POST/PATCH /api/v1/badge-definitions` · `POST /api/v1/badge-definitions/publish` | Badges | self · WELLNESS_ADMIN |
| insight | `GET /api/v1/me/insights/trends?from&to&activityType&granularity` | Personal trend charts | self |
| insight | `GET /api/v1/insights/nodes/{id}/trends` · `GET /api/v1/insights/nodes/{id}/children` | Aggregated trends, child breakdown | TEAM_LEAD/MANAGER/WELLNESS_ADMIN in scope |
| insight | `GET /api/v1/insights/team-goals/{id}/progress?date` | Team progress widget (k-anonymous) | goal participants |
| notification | `GET /api/v1/me/notifications?unread&cursor` · `POST /api/v1/me/notifications/{id}/read` · `POST /api/v1/me/notifications/read-all` | Inbox | self |
| notification | `GET/PUT /api/v1/me/notification-preferences` | Channels, quiet hours | self |

Frontend route mapping: `/habits` → habit + event-tracking · `/challenges` → challenge · `/analytics` → insight · `/admin` → identity (hierarchy, employees, roles) + habit catalog + badge definitions.

---

## 9. Cross-cutting concerns

### 9.1 Security

| Layer | Controls |
|---|---|
| Edge | CloudFront (TLS 1.2+, HSTS, security-headers policy incl. strict CSP), AWS WAF (AWS managed core/known-bad-inputs rules, rate-based rules sized for corporate NAT egress), S3 Origin Access Control |
| Network | VPC with public / app / data subnets in 3 AZs; ALB SG accepts 443 only from the CloudFront managed prefix list + secret origin header check; service SGs accept only ALB or BFF SG; RDS SG accepts 5432 only from service SGs; NACLs per tier; interface VPC endpoints (ECR, Logs, Secrets Manager, SQS, EventBridge, SES, STS, KMS, SSM) + gateway endpoints (S3, DynamoDB); NAT only for corporate IdP and webhooks |
| Identity | Email + password on identity-service's login page (bcrypt, lockout, generic errors; MFA is a later step); BFF session cookie `__Host-`, `Secure`, `HttpOnly`, `SameSite=Strict`, idle 30 min / absolute 8 h; refresh-token rotation; access tokens 10 min; RS256 keys from Secrets Manager rotated quarterly (new key published in JWKS ≥ 24 h before use); client-credentials for service-to-service with `internal:*` scopes |
| Application | Every service is an OAuth2 resource server (issuer, audience, expiry, signature); method security with `@authz`; Bean Validation on every input; DTOs only (entities never serialized); CSRF on BFF and login pages; Boot 4.1 HTTP-client SSRF filter for outbound webhooks; no secrets or wellness payloads in logs |
| Data | KMS CMKs for RDS, DynamoDB, SQS, EventBridge archive, Logs, S3; `sslmode=verify-full`; per-service DB users; PITR on RDS and DynamoDB; backups copied to a second region |
| IAM | One task role per service, one role per Lambda, scoped to named resources (e.g. `events:PutEvents` on `teampulse-bus` only); permission boundaries; IAM Access Analyzer in CI |
| Supply chain | Dependabot/Renovate; OWASP dependency check or Trivy FS scan; Trivy image scan + ECR enhanced scanning; CycloneDX SBOM per image; CodeQL/Semgrep; Spotless + SpotBugs/FindSecBugs |
| Account | AWS Organizations, separate dev/staging/prod accounts, SCPs (allowed regions, protect CloudTrail), CloudTrail org trail, GuardDuty, Security Hub, AWS Config |
| Assurance | STRIDE threat model per phase, authorization-matrix tests, ZAP baseline in staging, external pen test before go-live |

### 9.2 Resilience

| Pattern | Where | Default |
|---|---|---|
| Timeouts | Every outbound call | connect 500 ms; read 2 s internal, 5 s SES/webhooks; DB `statement_timeout` 5 s, `lock_timeout` 2 s |
| Circuit breaker (Resilience4j) | BFF routes; event-tracking → habit; notification → SES/Teams | count window 50, min calls 20, failure 50 %, slow call ≥ 2 s at 50 %, open 30 s, half-open 5 calls |
| Retry | Idempotent GETs and AWS SDK calls only | 3 attempts, exponential backoff 200 ms × 2 with jitter; never on 4xx except 429; never stacked with SDK retries |
| Bulkhead | Per downstream (virtual threads remove the natural thread-pool limit) | semaphore 25 concurrent calls |
| Rate limiter | BFF per user; SES sending | writes 60/min/user; SES below account send rate |
| Fallbacks | Leaderboard cache (15 s); habit projection → sync call → 503 + `Retry-After`; notifications stay `PENDING` and are retried | — |
| Queues | Every consumer behind SQS | visibility timeout 6 × handler timeout; `maxReceiveCount` 5 → DLQ; DLQ alarm at 1; redrive runbook |
| Lambda | Event source mappings | batch 10, partial batch failure reporting, max concurrency per mapping, reserved concurrency per function |
| Outbox | Producers | relay every 250 ms, `FOR UPDATE SKIP LOCKED`, `PutEvents` batches of 10, per-entry retry with backoff, alarm if oldest pending > 60 s |
| Graceful shutdown | All ECS services | `server.shutdown=graceful`, 25 s phase timeout, ECS `stopTimeout` 30 s, ALB deregistration delay 30 s |
| Data layer | RDS | Multi-AZ; AWS Advanced JDBC Wrapper Secrets Manager plugin (survives credential rotation); Hikari pool 10/task, `connectionTimeout` 2 s |
| Degradation | Identity down | Existing sessions keep working until refresh; JWKS cached; new logins fail with a friendly page |

```yaml
# application.yml (excerpt, shared defaults from tp-starter-*)
spring:
  threads.virtual.enabled: true
  lifecycle.timeout-per-shutdown-phase: 25s
  jpa:
    open-in-view: false
    hibernate.ddl-auto: validate
    properties:
      hibernate.jdbc.batch_size: 50
      hibernate.order_inserts: true
      hibernate.order_updates: true
      hibernate.query.fail_on_pagination_over_collection_fetch: true
  liquibase.enabled: false        # migrations run in the pre-deploy "migrate" task
  security.oauth2.resourceserver.jwt:
    issuer-uri: https://teampulse.example.com/auth
    jwk-set-uri: http://identity-service:8080/auth/oauth2/jwks   # internal via Service Connect
    audiences: teampulse-api
server:
  shutdown: graceful
management:
  server.port: 8081
  endpoint.health.probes.enabled: true
resilience4j:
  circuitbreaker.configs.default:
    sliding-window-type: COUNT_BASED
    sliding-window-size: 50
    minimum-number-of-calls: 20
    failure-rate-threshold: 50
    slow-call-duration-threshold: 2s
    slow-call-rate-threshold: 50
    wait-duration-in-open-state: 30s
    permitted-number-of-calls-in-half-open-state: 5
  timelimiter.configs.default.timeout-duration: 2s
```

### 9.3 Observability

- **Logs:** JSON (Spring Boot structured logging) with `traceId`, `spanId`, `service`, `env`, `orgId`; no payloads. Lambdas use Powertools logging.
- **Metrics:** Micrometer → OTLP → ADOT collector sidecar → CloudWatch. Business metrics: `activities_logged_total`, `challenge_joins_total`, `badges_awarded_total`, `notifications_sent_total{channel,result}`, `outbox_pending`, `outbox_oldest_age_seconds`, `insight_reconciliation_drift_pct`.
- **Traces:** OpenTelemetry → X-Ray; `traceparent` is copied into every event envelope so async hops join the trace.
- **Dashboards:** one per service, "Event pipeline" (outbox → bus → queues → Lambdas → DLQs), "Business KPIs", "SLOs".

**Alarm catalog** (case-study signals in bold; every alarm links to a runbook in `docs/runbooks/`):

| Signal | Metric | Initial threshold | Severity |
|---|---|---|---|
| **Latency** | ALB `TargetResponseTime` p95; `http.server.requests` p95 per route | > 500 ms for 5 of 10 min | Page |
| **API failures** | 5xx / requests (ALB + per service) | > 1 % for 5 min | Page |
| **Authentication issues** | BFF 401/403 rate; identity login failures and lockouts; token refresh failures; JWKS fetch errors | 401 > 5 % or login failures > 20 / 5 min | Page |
| **Queue depth** | `ApproximateNumberOfMessagesVisible`, `ApproximateAgeOfOldestMessage`; DLQ visible | age > 300 s; DLQ ≥ 1 | Page (prod DLQ) |
| **Service restarts** | ECS task-stopped events (EventBridge → metric), `RunningTaskCount` < desired, failed deployments | > 3 / 15 min | Page |
| Outbox lag | `outbox_oldest_age_seconds` | > 60 s | Page |
| Lambda health | Errors, throttles, duration near timeout | errors > 1 % | Ticket |
| Circuit open | `resilience4j_circuitbreaker_state{state="open"}` | > 2 min | Ticket |
| RDS | CPU, freeable memory, free storage < 20 %, connections > 80 % | — | Ticket / page |
| DynamoDB | Throttled requests, system errors | > 0 for 5 min | Ticket |
| Data drift | `insight_reconciliation_drift_pct` | > 0.5 % daily | Ticket |
| Cost | AWS Budgets | 80 % / 100 % | Email |

### 9.4 Configuration and secrets

| Kind | Where | Example |
|---|---|---|
| Static per-environment config ("ConfigMap" equivalent) | ECS task-definition environment variables (Terraform) | `TP_ENV`, endpoints, log level |
| Runtime-tunable config and simple flags | SSM Parameter Store (`/teampulse/<env>/<service>/…`) via Spring Cloud AWS with reload | k-anonymity threshold, feature flags |
| Secrets | Secrets Manager, injected as ECS `secrets` or read via Spring Cloud AWS; rotation enabled | DB credentials, token-signing keys, CloudFront origin-header secret, webhook secrets |

Images contain no configuration or secrets. If the platform ever moves to EKS, the same values map to ConfigMaps and External Secrets (ADR-008).

### 9.5 Performance and scaling

- **Design point:** 25,000 employees, 60 % daily active, ~4 activities per active user per day; peak 500 API req/s and 100 events/s (about 10× expected), headroom for 2×.
- **ECS:** 0.5 vCPU / 1 GB per task to start; min 2 tasks across AZs (3 for BFF and identity); target tracking on CPU 60 % and ALB requests per target; `notification-service` scales on queue backlog per task.
- **JVM:** Java 25, virtual threads, `-XX:MaxRAMPercentage=75`, `-XX:+ExitOnOutOfMemoryError`; optional Java 25 AOT cache in P7 to cut start-up time.
- **RDS:** connection budget = tasks × pool (≈ 6 services × 10 tasks × 10 = 600 at max scale); start on a memory-optimised Graviton class, scale vertically; RDS Proxy only if the budget is exceeded.
- **DynamoDB:** on-demand; per-employee partition keys for individual progress; hot-key watch on large team items (see §16).

### 9.6 Multi-organization readiness

Single company today, but `Organization` is the root of the hierarchy, so every table carries `org_id`, enforced by Hibernate's `@TenantId` discriminator with the tenant resolved from the token. DynamoDB keys and events carry `orgId`. Moving to multiple organizations later is a configuration exercise, not a migration (ADR-007).

### 9.7 Data protection

- **Lawful basis and participation:** participation is voluntary with explicit opt-in at first sign-in and a plain-language privacy notice; withdrawal triggers erasure. Legal/HR to confirm the basis under applicable law (GDPR / India's DPDP Act as relevant).
- **Erasure saga:** `EmployeeOffboarded` (or withdrawal) → every service deletes or anonymises personal data and emits `ErasureCompleted{service}` → identity tracks completion; alarm if any service has not confirmed within 30 days. Aggregates are kept (no personal data).
- **Export (right of access):** `GET /api/v1/me/export` (P7.4) → async job collects data from each service → S3 object behind a presigned URL valid for 24 h.
- **Rebuilds respect erasure:** full rebuilds re-emit from `tracking_db` (where erased data is gone), not from the EventBridge archive.

---

## 10. Repository and code structure

### 10.1 Monorepo layout

One repository and one Maven reactor (ADR-032). Each bounded context keeps its Lambdas next to the service that reads their table.

```
teampulse/
├── pom.xml                          # reactor: platform, the seven services, the local event router
├── platform/                        # tp-parent (BOMs, plugins, quality gates) + starters — infrastructure only
│   ├── tp-parent/  tp-starter-web/  tp-starter-security/  tp-starter-persistence/
│   ├── tp-starter-messaging/  tp-starter-observability/  tp-event-contracts/
│   └── tp-lambda-support/  tp-test-support/
├── services/
│   ├── identity/  habit/  notification/  web-bff/          # one Spring Boot service each
│   ├── event-tracking/{service, functions/streak-calculator}
│   ├── challenge/{challenge-table, service, functions/challenge-progress, functions/badge-evaluator}
│   └── insight/{insight-table, service, functions/insight-aggregator}
├── web/                             # SvelteKit 3 SPA (S3 + CloudFront; local: the nginx gateway)
├── deployment/
│   ├── local/                       # docker-compose.yml, Dockerfile (all services), gateway/, event-router/,
│   │                                # scripts/ (seed, smoke test), start.sh / start.ps1, stop.sh / stop.ps1
│   └── aws/                         # bootstrap/, modules/, stacks/teampulse, envs/{dev,staging,prod},
│                                    # events/routing.yaml (single source of truth, read by Terraform and the router)
├── docs/                            # architecture, local + AWS deployment, Backend.md, DECISIONS.md, runbooks/
└── .github/workflows/               # ci.yml, release.yml
```

Shared libraries carry **infrastructure only**, never domain logic, so services stay independently deployable.

### 10.2 Inside a service (hexagonal-lite, enforced by ArchUnit)

```
com.teampulse.<service>
├── api/             # @RestController, request/response records, mappers, @PreAuthorize
├── application/     # use cases (@Transactional), ports (interfaces), commands/queries
├── domain/          # entities, value objects, domain events — no Spring Web, no AWS SDK
└── infrastructure/  # JPA repositories, outbox adapter, SQS listeners, @HttpExchange clients, DynamoDB, config
```

ArchUnit rules: `domain` depends on nothing outside the JDK, Jakarta Persistence annotations and the shared value types; controllers never touch repositories; only `infrastructure` may import AWS SDK classes; every `@Entity` has `org_id`.

### 10.3 Local development

```bash
./deployment/local/start.sh       # whole system in Docker: http://localhost:5173 (details: docs/local-deployment.md)
```

After changing one service, rebuild only its container: `docker compose -f deployment/local/docker-compose.yml up -d --build habit`. The `local` profile runs migrations at start-up and swaps adapters (SES → SMTP to Mailpit, EventBridge → local router). Integration tests never depend on a running compose stack: they start their own Testcontainers.

### 10.4 Container image

```dockerfile
# syntax=docker/dockerfile:1
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY . .
ARG SERVICE
RUN ./mvnw -q -pl services/${SERVICE} -am -DskipTests package \
 && cp services/${SERVICE}/target/${SERVICE}.jar /app.jar

FROM eclipse-temurin:25-jdk AS extract
WORKDIR /x
COPY --from=build /app.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination out

FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app --uid 10001 app
WORKDIR /app
COPY --from=extract /x/out/dependencies/ ./
COPY --from=extract /x/out/spring-boot-loader/ ./
COPY --from=extract /x/out/snapshot-dependencies/ ./
COPY --from=extract /x/out/application/ ./
USER 10001
EXPOSE 8080 8081
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
```

ECS task: `readonlyRootFilesystem=true` with a writable `/tmp` volume, non-root user, no privileged mode, ADOT collector sidecar, health check on `/actuator/health/liveness` (port 8081, not routed by the ALB).

---

## 11. Environments and delivery

| Environment | AWS account | Purpose | Data |
|---|---|---|---|
| local | — | Developer machine, docker compose | Synthetic |
| dev | `tp-dev` | Continuous deployment from `main`; real-AWS integration tests | Synthetic |
| staging | `tp-staging` | Production-like; E2E, performance, ZAP, chaos experiments | Synthetic, prod-scale volume |
| prod | `tp-prod` | Production | Real |
| shared | `tp-shared` | ECR, CI roles, artifact signing | — |

**Pipeline (GitHub Actions, OIDC to AWS):**

1. **PR:** build · unit · ArchUnit · integration (Testcontainers) · contract tests · OpenAPI diff · event-schema compatibility · Liquibase update → rollback → update · SAST/SCA · Terraform `fmt/validate/tflint/checkov` + `plan`.
2. **Merge to `main`:** build image once (tag = git SHA, immutable) → Trivy scan (fail on HIGH/CRITICAL) → SBOM → push to ECR.
3. **Deploy dev:** run the **migration task** (same image, profile `migrate`, migrator DB user) → ECS deployment → smoke tests → real-AWS integration suite (bus → queues → Lambdas → tables).
4. **Promote to staging** (same digest): E2E · nightly Gatling · ZAP baseline · weekly AWS FIS experiment.
5. **Prod** (manual approval): migration task → **ECS built-in canary** (10 % for 10 min, then 100 %) with automatic rollback on 5xx/latency alarms → post-deploy smoke. Lambdas: published versions + `live` alias with gradual shift and alarm rollback.

**Schema changes use expand/contract:** release N adds (nullable column / new table), release N+1 switches reads/writes, release N+2 removes the old shape. A migration that would block (e.g. a large index) uses `CREATE INDEX CONCURRENTLY` in a non-transactional changeset.

Terraform owns infrastructure; the pipeline owns task-definition revisions (Terraform ignores `task_definition` changes on ECS services to avoid drift fights).

---

## 12. Implementation plan — phases and testable chunks

### 12.1 How to read the plan

- Each **chunk** is a vertical slice that can be built, tested, deployed to dev and demonstrated on its own — target size 2–5 developer-days.
- Test tags: **[U]** unit · **[I]** integration (Testcontainers) · **[C]** contract · **[A]** black-box API · **[E2E]** · **[P]** performance · **[S]** security · **[R]** resilience/chaos.
- Every chunk also meets the **Definition of Done** (§12.2). Phase exit criteria are gates: the next phase may start in parallel, but cannot ship to staging until the gate is green.

### 12.2 Definition of Done (every chunk)

1. Code merged with tests at the listed levels; coverage ≥ 80 % lines on `domain` + `application` packages.
2. OpenAPI and event schemas updated; no breaking change in v1.
3. Authorization tests for every new endpoint (allowed, denied, 404-on-foreign).
4. Metrics, structured logs and traces in place; new alarms have runbooks.
5. Liquibase changesets have rollbacks and pass update → rollback → update.
6. Deployed to dev by the pipeline; demo recorded or shown in sprint review.
7. ADR added or updated if a decision was made or changed.

### 12.3 Phase overview

| Phase | Goal | Indicative weeks* | User-visible outcome |
|---|---|---|---|
| **P0** Foundations | Walking skeleton through the full AWS path, CI/CD, platform starters | 1–3 | A "hello" endpoint served via CloudFront → ALB → ECS → RDS (the BFF joins the path in P1.7) |
| **P1** Identity & hierarchy | Email + password login, Org → BU → Account → Project → Employee, scoped roles, BFF | 3–6 | Employees sign in; admins manage hierarchy, people and grants; SPA gets role-based navigation |
| **P2** Habits | Activity catalog, private habits, team goals, filters | 6–8 | Employees create private habits and join team goals |
| **P3** Event Tracking & streaks | Activity capture, outbox → EventBridge, streak Lambda | 7–10 | Employees log activities and see progress rings and streaks |
| **P4** Challenges & badges | Lifecycle, enrollment, progress Lambda, leaderboards, badges | 10–13 | Teams compete; leaderboards and badges update within seconds |
| **P5** Insights | Aggregator Lambda, personal and manager analytics with k-anonymity | 12–14 | Employees see trend charts; managers see aggregated team trends only |
| **P6** Notifications | Inbox, milestones, reminders, SES | 13–15 | Reminders and milestone messages in-app and by email |
| **P7** Hardening & launch | Performance, resilience, security, privacy, operability, pilot | 15–19 | Production launch to a pilot BU, then everyone |

\*Assumes 5 backend engineers, 1 platform/DevOps engineer and 1 SDET; phases overlap where dependencies allow.

```mermaid
flowchart LR
  P0[P0 Foundations] --> P1[P1 Identity and hierarchy]
  P1 --> P2[P2 Habits]
  P2 --> P3[P3 Event Tracking and streaks]
  P1 --> P4[P4 Challenges and badges]
  P3 --> P4
  P3 --> P5[P5 Insights]
  P1 --> P6[P6 Notifications]
  P3 --> P6
  P4 --> P7[P7 Hardening and launch]
  P5 --> P7
  P6 --> P7
```

---

### Phase 0 — Foundations and walking skeleton

**Goal:** every later chunk lands on a working path to production.

#### P0.1 Repository, build and quality gates
- **Build:** Maven multi-module monorepo; parent POM importing Boot 4.1.x, Spring Cloud 2025.1.x and Spring Cloud AWS 4.0.x BOMs; Java 25 toolchain; Spotless, SpotBugs/FindSecBugs, JaCoCo, ArchUnit base rules; PR workflow with path filters per module.
- **Tests:** [U] sample ArchUnit rule fails on a deliberate violation; build reproducible from clean checkout.
- **Done when:** `./mvnw verify` is green in CI in < 10 min for an affected-module build.

#### P0.2 Platform starters v0
- **Build:** `tp-starter-web` (Problem Details, correlation ID, request logging), `tp-starter-observability` (JSON logs, OTel), `tp-starter-persistence` (BaseEntity with UUIDv7, `@Version`, auditing, `@TenantId` resolver), `tp-starter-security` (resource-server defaults, test-JWT minting), `tp-test-support` (PostgreSQL 18 Testcontainers with `@ServiceConnection`).
- **Tests:** [U] error handler emits RFC 9457 body with `traceId`; [I] correlation ID propagates into logs; [I] entity without `org_id` is rejected by ArchUnit; [I] optimistic lock conflict → 409.
- **Done when:** a template service consumes all starters with zero custom configuration.

#### P0.3 Service template and local environment
- **Build:** `template-service` with Liquibase baseline, actuator probes on port 8081, Dockerfile (§10.4), `docker-compose.yml`, `migrate` profile that runs Liquibase and exits.
- **Tests:** [I] container reaches readiness in < 30 s; [I] Liquibase update → rollback → update; [S] Trivy: no HIGH/CRITICAL; container runs as UID 10001 with read-only root FS.
- **Done when:** a new engineer runs the template locally in < 15 min from the README.

#### P0.4 Infrastructure baseline (Terraform)
- **Build:** accounts and state backend; VPC (3 tiers × 3 AZs, NACLs, VPC endpoints, NAT); CloudFront (S3 OAC + `/api/*`, `/bff/*`, `/auth/*` → ALB) + WAF; ALB with origin-secret rule; ECS cluster (Fargate, Container Insights, Service Connect namespace); ECR; RDS PostgreSQL 18 Multi-AZ with per-service databases and users; KMS keys; `teampulse-bus` + archive; base log groups, SNS alarm topics, budgets.
- **Tests:** [S] checkov/tflint clean; `terraform plan` shows no drift after apply; scripted checks: no public IPs on tasks, RDS not publicly accessible, S3 public access blocked, ALB unreachable except via CloudFront.
- **Done when:** dev environment exists and is fully reproducible from code.

#### P0.5 Delivery pipeline
- **Build:** image build → scan → SBOM → push (immutable SHA tag) → migration task → ECS canary deployment with alarm rollback → smoke test; environment protection rules for staging/prod.
- **Tests:** [R] a deliberately failing health check triggers automatic rollback (verified once and recorded); [S] pipeline uses OIDC, no static keys.
- **Done when:** `template-service` deploys to dev on every merge and serves `GET /api/v1/hello` through CloudFront → ALB → (temporary route) → ECS → RDS.

**P0 exit gate:** walking skeleton live in dev; dashboards show the request; alarm fires on induced 5xx.

---

### Phase 1 — Identity, organization hierarchy and access

**Goal:** who people are, where they sit in the organization, and what they may see.

#### P1.1 Organization hierarchy
- **Build:** `org_node` + typed tables (§4.2); create BU / Account / Project under the correct parent; rename; archive (with cascade flag); **move** an Account or Project with transactional subtree path rewrite; `GET /org/tree`; audit event for every mutation; outbox events `OrgNode*`.
- **Tests:** [I] DB rejects a Project under a BU (composite FK + CHECK); [I] sibling code uniqueness; [U] jqwik property test — after random sequences of create/move/archive, every path equals parent path + `/` + id; [A] 201/400/404/409/412 cases; [S] non-ORG_ADMIN → 403.
- **Done when:** admins can build the sample hierarchy (§4.1) through the API and the integrity check job reports 0 violations.

#### P1.2 Employees and memberships
- **Build:** employee CRUD; effective-dated memberships with project role; one active primary membership; HRIS CSV import job (validate → upsert by `employee_no` → report); offboarding (status `LEAVER`, `EmployeeOffboarded`).
- **Tests:** [I] importing the same file twice creates no duplicates; [I] moving an employee closes the old membership and opens a new one; [I] partial unique index blocks two active primaries; [A] import report lists row-level errors without aborting valid rows.
- **Done when:** a 25,000-row sample file imports in < 2 min in dev.

#### P1.3 Access roles, grants and derivation rules
- **Build:** role catalog (seeded by Liquibase) with allowed scope types; grant/revoke with expiry; self-grant prohibited; optional derivation rules (project role → access grant) marked `DERIVED`; `GET /api/v1/me` with profile, home path and effective grants.
- **Tests:** [U] permission mapping table test; [A] **authorization matrix** — parameterized role × scope × target node → expected 200/403/404 for every endpoint (grows with each phase); [I] self-grant rejected by DB constraint; [I] expired grant not effective.
- **Done when:** the matrix suite runs in CI and covers all P1 endpoints.

#### P1.4 Authentication and token service
- **Build:** Spring Security Authorization Server in `identity-service` under `/auth`; email + password login page (bcrypt, lockout, generic errors); unknown email or leaver → the same "don't match" message; registered clients: `web-bff` (confidential, authorization code + PKCE, refresh-token rotation) and one client-credentials client per service; token customizer adds `org`, `home`, `grants`, `tz`; signing keys from Secrets Manager with JWKS rotation; Spring Session JDBC for login state across tasks.
- **Tests:** [I] full code flow through the login page in Testcontainers; [I] claims match `/me`; [I] leaver cannot obtain or refresh tokens; [I] key rotation — tokens signed by the old key stay valid until expiry, new tokens use the new key; [S] refresh-token reuse revokes the token family.
- **Done when:** a test employee signs in with email + password in dev and receives correct claims.

#### P1.5 Security starter v1 in every service
- **Build:** issuer/audience/expiry validation; `Grant`/`Permission` model; `@authz` evaluator backed by a local node directory; 404-on-foreign helper; client-credentials client support for internal calls.
- **Tests:** [U] tampered, expired, wrong-audience tokens → 401; [U] grant prefix matching on segment boundaries (`/a/b` must not cover `/a/bc`); [C] shared security contract test executed by every service's build.
- **Done when:** all services reject unauthenticated traffic and pass the shared contract test.

#### P1.6 Outbox and event publishing v1
- **Build:** `tp-starter-messaging` outbox writer + relay (`SKIP LOCKED`, batches of 10, backoff), EventBridge adapter, SQS consumer base with `processed_message` de-duplication; identity publishes `OrgNode*` and `Employee*`.
- **Tests:** [I] transaction rollback → no outbox row → no event; [I] two concurrent relays never publish the same row in the same cycle; [C] payloads validate against JSON Schemas; real-AWS stage: event lands in the archive and in a test queue.
- **Done when:** outbox lag p95 < 1 s in dev.

#### P1.7 `web-bff`
- **Build:** Spring Cloud Gateway Server Web MVC; OIDC login/logout; `__Host-` session cookie (Spring Session JDBC); CSRF; `TokenRelay` + cookie stripping; route table (§8.2); per-route timeouts, circuit breakers and Problem Details fallbacks; per-user rate limits; `/internal/**` blocked; `GET /bff/me`.
- **Tests:** [I] end-to-end login through the login page → session cookie → relayed request carries a Bearer token and no cookie; [S] request without CSRF header → 403; [S] `/internal/**` → 404; [R] Toxiproxy latency on a downstream opens the route's circuit and returns a 503 Problem Details within the timeout.
- **Done when:** the SPA team can sign in against dev and call `/bff/me`.

**P1 exit gate:** email + password login in dev; authorization matrix green; org and employee events visible on the bus; threat model for identity reviewed.

---

### Phase 2 — Habit Service

**Goal:** personal goals and team goals, with privacy built in.

#### P2.1 Activity type catalog
- **Build:** catalog CRUD (WELLNESS_ADMIN) with unit, per-event and per-day bounds, `sensitive` flag; seeded defaults; `ActivityTypeChanged`.
- **Tests:** [A] only WELLNESS_ADMIN can modify; [U] bounds validation; [C] event schema.
- **Done when:** the SPA can render activity-type filters from the API.

#### P2.2 Private habits
- **Build:** create/update/pause/archive habits with target, period (DAILY/WEEKLY), schedule and reminder time; `Habit*` events.
- **Tests:** [A] another employee or a manager requesting the habit → **404**; [U] unit must match the activity type; [I] `If-Match` mismatch → 412.
- **Done when:** an employee manages their habits end to end in dev.

#### P2.3 Team goals
- **Build:** TEAM_LEAD/MANAGER/WELLNESS_ADMIN create goals for a node inside their grant; employees whose home path is under the node can opt in or out; `TeamGoal*` events.
- **Tests:** [A] employee outside the subtree cannot see or join (404); [A] creator outside scope → 403; [U] goal cannot reference a sensitive activity type.
- **Done when:** a team goal can be created for Project "TeamPulse" and joined by its members only.

#### P2.4 Search and filters
- **Build:** cursor pagination and filters (`activityType`, `status`, `from`/`to`, `q`) on habits and team goals; supporting indexes.
- **Tests:** [A] parameterized filter combinations; [I] pagination is stable while inserts happen; [I] query-count assertion (no N+1); [P] p95 < 100 ms at 50 req/s on one task.
- **Done when:** the SPA's reactive filter controls work against dev.

#### P2.5 Internal habit API
- **Build:** `GET /internal/v1/habits/{id}` for event-tracking (client credentials, `internal:habit.read`).
- **Tests:** [S] user tokens rejected; [C] consumer-driven contract with `event-tracking-service`.
- **Done when:** contract published and verified in both builds.

**P2 exit gate:** privacy suite P1 passes for habits; contracts published.

---

### Phase 3 — Event Tracking and streaks (case-study steps ③④⑤)

**Goal:** capture activity reliably and turn it into progress and streaks within seconds.

#### P3.1 Habit projection
- **Build:** SQS consumer of `Habit*`, `TeamGoal*`, `ActivityTypeChanged` → `habit_ref`; version check ignores stale updates.
- **Tests:** [I] duplicate delivery → no change; [I] older version ignored; [I] poison message → DLQ after 5 receives.
- **Done when:** projection lag p95 < 2 s in dev.

#### P3.2 Activity logging API
- **Build:** `POST /api/v1/activities` with `Idempotency-Key`; validation (habit ownership or team-goal eligibility, type/unit match, bounds, `occurredAt` not in the future and ≤ 7 days old); local date from the employee's timezone; insert into the monthly-partitioned `activity_event` (pg_partman) and the outbox in one transaction; projection miss → sync habit call behind a circuit breaker.
- **Tests:** [A] same key + same body → same response; same key + different body → 422; [I] rows land in the right partition; [R] Toxiproxy makes habit-service slow → circuit opens → 503 + `Retry-After` within 2 s; [P] p95 < 200 ms at 50 req/s on one task.
- **Done when:** activities are accepted and visible in `GET /me/activities`.

#### P3.3 `ActivityCompleted` on the bus
- **Build:** outbox events with org-path snapshot and habit-target snapshot; EventBridge rules → queues for streak, progress, badge, insight and notification consumers (from `routing.yaml`).
- **Tests:** [C] schema validation; real-AWS stage: one activity produces exactly one message in each subscribed queue; [I] outbox lag metric emitted.
- **Done when:** the event pipeline dashboard shows end-to-end flow in dev.

#### P3.4 `streak-calculator` Lambda
- **Build:** Java 25 handler with SnapStart and Powertools; transactional idempotency marker + day-sum update; recompute the current streak from day items (period = DAILY or WEEKLY; streak survives until a full period is missed); write streak item; emit `StreakUpdated` and milestone events; handle `ActivityRetracted` and target changes.
- **Tests:** [U] table-driven streak cases — gaps, duplicates, out-of-order, retraction, weekly targets, `Asia/Kolkata` (no DST) and `Europe/Berlin` (DST) boundaries; [I] DynamoDB Local integration; [U] no credentials, clocks or random seeds captured during SnapStart init.
- **Done when:** activity → updated streak in DynamoDB p95 < 10 s in dev.

#### P3.5 Progress and streak APIs
- **Build:** `GET /me/progress?date` (today's sum vs target per active habit, for progress rings/cards) and `GET /me/streaks`.
- **Tests:** [A] owner-only; [I] values equal a recomputation from raw events (golden dataset).
- **Done when:** the SPA renders progress rings from live data.

#### P3.6 Retraction
- **Build:** `DELETE /api/v1/activities/{id}` within 24 h → status `RETRACTED` → `ActivityRetracted`.
- **Tests:** [A] after 24 h → 409; [I] retracting twice is idempotent; [E2E] streak drops back after retraction.
- **Done when:** mistakes can be corrected end to end.

**P3 exit gate:** replay test — re-emitting one day of `ActivityCompleted` events from `tracking_db` into a fresh table produces identical streak state.

---

### Phase 4 — Challenges, leaderboards and badges (steps ① and ⑤)

**Goal:** fair, privacy-safe team competition.

#### P4.1 Challenge lifecycle
- **Build:** create/edit/publish/cancel within the creator's grant; scope node, team level (PROJECT/ACCOUNT/BU), activity types (non-sensitive), metric (`SUM_QUANTITY`, `ACTIVE_DAYS`, `COUNT_EVENTS`), daily cap, window; state machine with optimistic locking; `Challenge*` events; list filters (status, activity type, date range, eligible/managed).
- **Tests:** [U] state-transition table; [A] scope violations → 403; concurrent edits → 412; [C] event schemas.
- **Done when:** a manager publishes a challenge for BU "Digital Engineering" in dev.

#### P4.2 Enrollment
- **Build:** join (eligibility: home path under the challenge scope, status PUBLISHED/ACTIVE), leave, alias, individual-board opt-in (default off); team node snapshot at join; `ChallengeJoined/Left`.
- **Tests:** [A] ineligible → 404; [A] double join with the same `Idempotency-Key` → one enrollment; [A] leave after end → 409.
- **Done when:** employees can join from the challenge list.

#### P4.3 `challenge-progress` Lambda
- **Build:** challenge and enrollment projections; scoring of `ActivityCompleted` (and compensation for `ActivityRetracted`) in one `TransactWriteItems` (idempotency marker + daily cap + individual + team); per-capita team score; `ChallengeProgressUpdated`.
- **Tests:** [I] 1,000 concurrent events for one team → exact totals; [I] duplicates never double count; [U] daily cap and window boundaries in participant local time; [U] scoring table tests for each metric.
- **Done when:** activity → leaderboard change p95 < 15 s in dev.

#### P4.4 Leaderboards
- **Build:** team board (rank, per-capita score, participation rate, caller's team rank; teams with < k members shown as "not enough participants"); individual board from the sparse GSI (opted-in aliases only); 15 s cache.
- **Tests:** [U] jqwik property — a non-opted-in employee never appears in any individual board; [A] team with 4 members is not scored; [U] deterministic tie-breaks.
- **Done when:** leaderboard tables render in the SPA.

#### P4.5 Badges
- **Build:** badge definitions and versioned rules (STREAK_REACHED, FIRST_ACTIVITY, TOTAL_QUANTITY, CHALLENGE_COMPLETED, TEAM_PODIUM); publish snapshot (`BadgeRulesPublished`); `badge-evaluator` awards exactly once (conditional put); `BadgeAwarded`; `GET /me/badges`.
- **Tests:** [U] rule evaluation tables; [I] re-delivery and rule re-publish never re-award; [A] only WELLNESS_ADMIN manages definitions.
- **Done when:** a 7-day streak awards the "Week Warrior" badge in dev.

#### P4.6 Close-out
- **Build:** hourly Scheduler tick → close challenges whose window has ended in every participant timezone + 24 h grace; persist final standings in `challenge_result`; `ChallengeCompleted`.
- **Tests:** [U] late events inside the grace window count, after close-out they do not; [I] tick delivered twice closes once.
- **Done when:** completed challenges show final standings.

**P4 exit gate:** E2E — join → log → leaderboard → badge in < 30 s; privacy suites P2–P4 green for challenge APIs.

---

### Phase 5 — Insights (steps ⑥⑦)

**Goal:** useful analytics that never expose individuals.

#### P5.1 `insight-aggregator` Lambda
- **Build:** node directory from `OrgNode*`; per-event rollups for each ancestor in the org-path snapshot (Project → Account → BU → Org) by day/week/month and activity type; distinct-participant counters via HMAC markers; personal daily items; team-goal rollups; excludes sensitive types from shared rollups; erasure handler.
- **Tests:** [I] rollups correct at all four levels for a golden dataset; [U] sensitive types never reach node items; [I] duplicates are no-ops.
- **Done when:** rollups appear in dev within 10 s of an activity.

#### P5.2 Personal insights API
- **Build:** `GET /me/insights/trends` (granularity day/week/month).
- **Tests:** [A] owner-only; [I] values equal raw-event recomputation.
- **Done when:** personal trend charts render in the SPA.

#### P5.3 Manager and wellness-admin insights API
- **Build:** node trends and child breakdowns; scope via grants + node directory; **k-anonymity** (suppress cells with < k participants) and **complementary suppression** (if exactly one child is suppressed, also suppress the next-smallest so it cannot be derived by subtraction); team-goal progress.
- **Tests:** [A] manager of Account A: own subtree 200, sibling account 404; [U] k − 1 participants → suppressed, k → shown; [U] complementary suppression cases; [S] no response contains employee identifiers (schema assertion).
- **Done when:** a manager sees aggregated trends for their subtree only.

#### P5.4 Reconciliation and rebuild
- **Build:** daily reconciliation (counts per project per day: `tracking_db` vs `tp-insights`) → drift metric; rebuild tool that re-emits from `tracking_db` into a versioned table, then switches the read alias (Parameter Store).
- **Tests:** [I] rebuild produces identical aggregates (checksum); drift > 0.5 % raises the alarm.
- **Done when:** runbook rehearsed in staging.

**P5 exit gate:** privacy review sign-off on insight APIs; reconciliation drift 0 for 7 consecutive days in staging.

---

### Phase 6 — Notifications (step ⑧)

**Goal:** timely, respectful nudges.

#### P6.1 Recipients, preferences and inbox
- **Build:** recipient projection from `Employee*`; preferences (channels, quiet hours, timezone); inbox list/read/read-all.
- **Tests:** [A] owner-only; [I] preference changes apply to the next dispatch; [I] leaver's data removed on `EmployeeOffboarded`.
- **Done when:** the SPA shows an inbox badge count.

#### P6.2 Milestone and challenge messages
- **Build:** consume `BadgeAwarded`, `StreakMilestoneReached`, `ChallengeProgressUpdated` (50 % / 100 %), `ChallengePublished` (in-app fan-out to eligible recipients in batches), `ChallengeCompleted`; templates; de-duplication key per (recipient, type, reference).
- **Tests:** [I] duplicate events → one notification; [U] template snapshot tests; [I] fan-out of 10,000 recipients completes in < 2 min.
- **Done when:** badge and milestone messages appear in the inbox in dev.

#### P6.3 Reminders
- **Build:** reminder schedules from `Habit*`; 15-minute Scheduler tick → due reminders by local time slot; skip if the habit is already done today (completion markers from `ActivityCompleted`); respect quiet hours; one reminder per (habit, date).
- **Tests:** [U] timezone and DST matrix; [I] tick delivered twice → one reminder; [I] done-today → no reminder.
- **Done when:** a reminder arrives at the configured local time in dev.

#### P6.4 Email channel and resilience
- **Build:** SES adapter (Spring Cloud AWS SES) with circuit breaker, retry and rate limiter; table-backed dispatch queue; bounce/complaint handling (SES → SNS → SQS → suppression list); optional Teams webhook adapter behind a flag with the SSRF filter.
- **Tests:** [R] WireMock/Toxiproxy SES failure → circuit opens → messages stay `PENDING` and are delivered after recovery with no loss; [I] bounced address is suppressed; [S] webhook to a private IP range is blocked.
- **Done when:** failure injection in staging shows zero lost notifications.

**P6 exit gate:** reminders and milestones delivered in staging; DLQs empty after a 24 h soak.

---

### Phase 7 — Production hardening and launch

#### P7.1 Performance and capacity
- **Build:** Gatling scenarios: morning peak (500 req/s mixed), event burst (100 events/s), leaderboard storm; tune autoscaling, pools, Lambda concurrency; optional Java 25 AOT cache for faster task start.
- **Tests:** [P] SLOs (§15) met at 2× design load for 30 min; 8 h soak with flat heap after GC and no connection leaks.
- **Done when:** capacity report signed off.

#### P7.2 Resilience and disaster recovery
- **Build:** AWS FIS experiments — stop 50 % of tasks in one AZ, inject latency into identity, force RDS Multi-AZ failover, throttle one Lambda; backup copies to a second region; restore drill; DLQ redrive drill.
- **Tests:** [R] each experiment has a written hypothesis and pass criteria (e.g. RDS failover → write errors < 2 min, zero data loss; AZ loss → SLOs hold).
- **Done when:** RPO ≤ 5 min and RTO ≤ 2 h demonstrated for the single-region failure modes.

#### P7.3 Security assurance
- **Build:** threat-model review, external pen test, ZAP full scan, IAM Access Analyzer zero findings, secrets-rotation drill, WAF tuning, vulnerability SLAs (critical 7 days, high 30 days).
- **Tests:** [S] all critical/high findings fixed or formally accepted.
- **Done when:** security sign-off.

#### P7.4 Privacy and compliance
- **Build:** DPIA sign-off; retention jobs verified; erasure saga end to end with tracker alarm; `GET /me/export`; consent screen copy agreed with HR/legal.
- **Tests:** [E2E] offboard a test employee → all services confirm erasure; export contains every category of the employee's data and nothing about others.
- **Done when:** privacy sign-off.

#### P7.5 Operability
- **Build:** dashboards, alarm catalog (§9.3) with runbooks, SLO burn-rate alerts, on-call rota, ops tooling (replay, redrive, rebuild), cost alarms.
- **Tests:** game day — on-call resolves three injected incidents using runbooks only.
- **Done when:** operations readiness review passed.

#### P7.6 Launch
- **Build:** production hierarchy import from HRIS; role grants seeded; pilot BU via feature flag; hypercare (2 weeks) then org-wide rollout.
- **Tests:** [E2E] smoke suite in prod after each step.
- **Done when:** pilot KPIs (adoption, error budget, support tickets) meet the agreed thresholds.

---

## 13. Testing strategy

| Level | Scope | Tools | Runs |
|---|---|---|---|
| Unit | Domain rules, scoring, streaks, privacy filters, mappers | JUnit Jupiter, AssertJ, Mockito, jqwik | Every PR |
| Architecture | Layering, tenant column, no AWS SDK in domain | ArchUnit | Every PR |
| Persistence | Liquibase, constraints, queries, partitions | Testcontainers PostgreSQL 18, `@DataJpaTest`, query-count assertions | Every PR |
| Integration | Service with real DB/queues/tables | Testcontainers (PostgreSQL, DynamoDB Local, ElasticMQ, Toxiproxy), WireMock | Every PR |
| Contract | REST between services; events producer ↔ consumer | Spring Cloud Contract; JSON Schema validation; OpenAPI diff | Every PR |
| Real-AWS integration | EventBridge rules, IAM, SQS → Lambda wiring, SES sandbox | JUnit suite against dev account | After deploy to dev |
| API / E2E | User journeys through BFF | REST Assured + scripted email + password login (staging) | After deploy to staging |
| Authorization matrix | Every endpoint × role × scope | Parameterized API tests | Every PR + staging |
| Performance | Peaks, bursts, soak | Gatling (Java DSL) | Nightly staging; before release |
| Security | DAST, dependencies, images, IaC | ZAP, Trivy, CodeQL/Semgrep, checkov | Every PR / nightly |
| Resilience | Fault injection | Toxiproxy (local/CI), AWS FIS (staging) | Weekly / before release |

**Gates:** coverage ≥ 80 % on `domain` + `application`; zero HIGH/CRITICAL vulnerabilities; no breaking OpenAPI or event-schema change; Liquibase rollback test passes; authorization matrix green.

**Test data:** synthetic only outside prod (generator for hierarchy, employees and 13 months of activity); never copy production data to lower environments.

---

## 14. Production readiness checklist

- [ ] SLOs defined, dashboards live, alarms routed with runbooks
- [ ] Authorization matrix and privacy suites (P1–P5) green; DPIA signed
- [ ] Pen test complete; critical/high fixed; WAF tuned
- [ ] RDS Multi-AZ, PITR, cross-region backup copies; restore drill done
- [ ] DynamoDB PITR, deletion protection, TTL verified
- [ ] All queues have DLQs, alarms and a tested redrive runbook
- [ ] Outbox lag, circuit-breaker and reconciliation alarms in place
- [ ] Secrets rotation tested; no secrets in images, env files or logs
- [ ] Canary deployment + automatic rollback proven in prod-like env
- [ ] Load test at 2× design point passed; soak passed
- [ ] FIS experiments passed (AZ loss, RDS failover, dependency latency)
- [ ] Retention jobs and erasure saga verified end to end
- [ ] On-call rota, escalation paths and game day complete
- [ ] Cost budget and alarms configured
- [ ] Data import from HRIS rehearsed; rollback plan for launch documented

---

## 15. Non-functional requirements and SLOs

| Area | Target |
|---|---|
| Availability (BFF + APIs) | 99.9 % monthly |
| Latency | p95 < 300 ms reads, < 500 ms writes (at BFF) |
| Event freshness | Activity → streak/progress/rollup p95 < 15 s; p99 < 60 s |
| Notification timeliness | Milestones p95 < 2 min; reminders within the 15-minute slot |
| Durability | Zero accepted activities lost (outbox + PITR) |
| RPO / RTO | ≤ 5 min / ≤ 2 h for single-region failures; region loss: rebuild in second region from backups (RTO ≤ 24 h) |
| Privacy | k ≥ 5 for every shared figure; owner-only personal data; erasure ≤ 30 days |
| Security | OWASP ASVS Level 2 target; critical vulnerabilities fixed ≤ 7 days |
| Scalability | 2× design point without code change |
| List / filter responsiveness | List endpoints p95 < 150 ms with filters applied |

---

## 16. Risks and mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Re-identification through aggregates (small teams, differencing) | Privacy breach, loss of trust | k-anonymity + complementary suppression; no drill-down below Project; privacy test suites; DPIA |
| Microservice + Lambda complexity is high for the load | Slower delivery, higher cost | Shared starters, templates, `routing.yaml` single source of truth; ADR-001 records the trade-off; services kept independently deployable but could be merged later |
| Duplicate / out-of-order events | Wrong streaks or scores | Idempotency markers in the same transaction as the write; recompute-based streaks; reconciliation |
| Hot keys in DynamoDB for very large teams or challenges | Throttling | Per-employee keys; team items are the only shared counters; write-shard team counters if a challenge exceeds ~300 events/s |
| Authorization server is security-critical custom code | Token compromise | Standard Spring Security module, minimal customization, pen test, key rotation, short TTLs, refresh-token rotation |
| BFF / identity on the critical path | Outage of all APIs | ≥ 3 tasks across AZs, autoscaling, no business logic in BFF, canary deploys |
| HRIS data quality (wrong hierarchy, wrong derived grants) | Wrong access | Import validation report, derived grants audited and reviewable, ORG_ADMIN approval for bulk changes |
| Cost of NAT gateways and interface endpoints across 3 AZs | Budget | Dev uses a single NAT and fewer endpoints; review at P7.1 |
| Cold starts on Lambda | Slower event freshness | SnapStart; no Spring in functions; small dependency sets |
| Gaming (inflated activities) | Unfair leaderboards | Per-event/day bounds, daily caps, 7-day backfill limit, anomaly report (v2) |

---

## 17. Assumptions and open questions

| # | Assumption / question | Default used in this plan | Owner |
|---|---|---|---|
| A1 | Sign-in method | Email + password on identity-service's own login page; corporate SSO is not required (ADR-005, amendment 2) | Product / IT |
| A2 | AWS region and data residency | `ap-south-1`, backups copied to `ap-south-2` | Architecture / Legal |
| A3 | Headcount and growth | 25,000 employees, design point in §9.5 | Product |
| A4 | HRIS source of the hierarchy | Nightly CSV export; SCIM provisioning as a later option | HR systems |
| A5 | Retention periods and lawful basis | §7.3 values | Legal / HR |
| A6 | k-anonymity threshold | k = 5 for all orgs | Privacy office |
| A7 | Notification channels | In-app + email in v1; Teams later behind a flag | Product |
| A8 | Wearable integrations | Out of scope v1; `source=INTEGRATION` reserved | Product |
| A9 | Multiple legal entities as separate Organizations | Supported by design (§9.6), single org at launch | Architecture |
| A10 | Accessibility / localisation of notification templates | English at launch, i18n-ready templates | Product |

---

## 18. Glossary

| Term | Meaning |
|---|---|
| Home node | The node of an employee's active primary membership; determines eligibility for team goals and challenges |
| Grant | An access role assigned at a node (`ROLE:/path`); covers the node's subtree |
| Org-path snapshot | The employee's home path copied into an event at the time it happened |
| k-anonymity | A shared figure is shown only if at least k different people contributed |
| Complementary suppression | Hiding an extra cell so a suppressed value cannot be derived by subtraction |
| Outbox | Table written in the same transaction as business data, relayed to the event bus |
| BFF | Backend-for-frontend: the server-side component that holds the user's tokens and session |
| Expand/contract | Zero-downtime schema change in three releases |

---

## 19. References

- Spring Boot 4.1.0 release — https://spring.io/blog/2026/06/10/spring-boot-4/ · 4.1.1 — https://spring.io/blog/2026/08/20/spring-boot-4-1-1-available-now/
- Spring Boot 4.1 highlights (gRPC, SSRF mitigation, OpenTelemetry env vars) — https://infoq.com/news/2026/06/spring-boot-4-1
- Spring Cloud 2025.1.2 (Boot 4.1 compatibility) — https://spring.io/blog/2026/06/11/spring-cloud-2025-1-2-aka-oakwood-has-been-released/
- Spring Cloud AWS 4.0.0 — https://newreleases.io/project/github/awspring/spring-cloud-aws/release/v4.0.0
- Spring Authorization Server moved into Spring Security 7 — https://spring.io/blog/2025/09/11/spring-authorization-server-moving-to-spring-security-7-0
- Spring Authorization Server SPA guidance (no refresh tokens for public clients, BFF recommended) — https://docs.spring.io/spring-authorization-server/docs/1.1.1/reference/html/guides/how-to-pkce.html
- Spring Cloud Circuit Breaker Resilience4j starters — https://docs.spring.io/spring-cloud-circuitbreaker/reference/5.0/spring-cloud-circuitbreaker-resilience4j/starters.html
- AWS Lambda Java 25 runtime with SnapStart — https://aws.amazon.com/about-aws/whats-new/2025/11/aws-lambda-java-25
- Amazon ECS built-in blue/green — https://aws.amazon.com/about-aws/whats-new/2025/07/amazon-ecs-built-in-blue-green-deployments/ · linear and canary — https://aws.amazon.com/blogs/containers/gradual-deployments-in-amazon-ecs-with-linear-and-canary-strategies
- Amazon RDS for PostgreSQL 18 — https://aws.amazon.com/about-aws/whats-new/2025/11/amazon-rds-postgresql-major-version-18
- LocalStack single image requiring an auth token (Mar 2026) — https://blog.localstack.cloud/localstack-single-image-next-steps/
- Testcontainers 2 artifact renames — https://docs.openrewrite.org/recipes/java/testing/testcontainers/testcontainers2dependencies
