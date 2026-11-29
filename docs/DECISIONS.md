# TeamPulse Backend — Architecture Decision Log

Companion to [`Backend.md`](Backend.md) and [`backend-architecture.drawio`](backend-architecture.drawio).
Each record states the **context**, the **decision**, the **alternatives** considered, the **trade-offs** accepted and **when to revisit**. Records are immutable once accepted: a changed decision gets a new ADR that supersedes the old one.

**Statuses:** Proposed · Accepted · Superseded by ADR-xxx · Deprecated. All records below: **Accepted, 25 Nov 2026** (to be confirmed at the P1 design review).

---

## Index

| ADR | Decision | Area |
|---|---|---|
| [001](#adr-001--service-decomposition) | Six case-study services + `web-bff`; org hierarchy lives inside `identity-service` | Structure |
| [002](#adr-002--organization-hierarchy-persistence) | `org_node` supertype + typed tables, materialized path, DB-enforced levels | Data |
| [003](#adr-003--a-team-is-a-hierarchy-node) | A "team" is a hierarchy node (Project by default) | Domain |
| [004](#adr-004--scoped-rbac-on-the-hierarchy) | Access roles granted at a node, covering its subtree | Security |
| [005](#adr-005--authentication-authorization-server-in-identity-service-browser-access-through-a-bff) | Spring Security Authorization Server in identity; email + password login; browsers go through a BFF | Security |
| [006](#adr-006--privacy-model-p1p5-and-k-anonymity) | Privacy rules P1–P5, k = 5, complementary suppression | Privacy |
| [007](#adr-007--multi-organization-readiness) | `org_id` discriminator via Hibernate `@TenantId` | Data |
| [008](#adr-008--container-platform-ecs-on-fargate-kubernetes-not-required) | ECS on Fargate; Kubernetes not required | Platform |
| [009](#adr-009--edge-and-ingress) | CloudFront (S3 + ALB) + WAF; ALB fronts only BFF and `/auth` | Platform |
| [010](#adr-010--service-to-service-communication) | Minimal sync calls; Service Connect; client-credentials tokens | Integration |
| [011](#adr-011--relational-database-topology) | RDS PostgreSQL 18 Multi-AZ, logical DB per service on a shared instance | Data |
| [012](#adr-012--persistence-conventions) | JPA/Hibernate 7 conventions, UUIDv7, optimistic locking | Data |
| [013](#adr-013--schema-migrations-with-liquibase) | Liquibase as a pre-deploy task, expand/contract | Delivery |
| [014](#adr-014--dynamodb-usage) | One DynamoDB table per bounded context | Data |
| [015](#adr-015--messaging-topology) | EventBridge bus → SQS per consumer (+DLQ) → Lambda/ECS | Integration |
| [016](#adr-016--transactional-outbox) | Transactional outbox with in-service relay | Integration |
| [017](#adr-017--event-contracts-and-versioning) | Envelope, JSON Schema, `.vN` detail-types, org-path snapshot | Integration |
| [018](#adr-018--lambda-design) | Java 25 + SnapStart, no Spring, outside the VPC, transactional idempotency | Compute |
| [019](#adr-019--resilience-patterns-and-library) | Resilience4j via Spring Cloud Circuit Breaker; one policy set | Resilience |
| [020](#adr-020--leaderboard-scoring) | Per-capita team scores, daily caps, k-minimum team size | Domain |
| [021](#adr-021--scheduling) | EventBridge Scheduler ticks → SQS | Integration |
| [022](#adr-022--notification-channels) | In-app + SES email in v1; webhooks later with SSRF guard | Integration |
| [023](#adr-023--observability) | OTel → ADOT → CloudWatch/X-Ray; alarm catalog | Operations |
| [024](#adr-024--configuration-and-secrets) | Env vars + Parameter Store + Secrets Manager with rotation | Security |
| [025](#adr-025--build-and-runtime-baseline) | Java 25, Boot 4.1, Spring Cloud 2025.1, Maven monorepo | Build |
| [026](#adr-026--container-image-strategy) | Multi-stage Dockerfile, layered jar, non-root, read-only FS | Build |
| [027](#adr-027--test-strategy-and-aws-emulation) | Testcontainers + DynamoDB Local + ElasticMQ; real-AWS stage; no LocalStack dependency | Quality |
| [028](#adr-028--infrastructure-as-code-and-delivery) | Terraform; GitHub Actions OIDC; ECS canary with alarm rollback | Delivery |
| [029](#adr-029--api-conventions) | REST + Problem Details + cursor pagination + idempotency keys | API |
| [030](#adr-030--retention-erasure-and-replay) | 13-month raw retention, erasure saga, rebuild from RDS | Privacy |
| [031](#adr-031--one-repository-per-bounded-context) | ~~One Git repository per bounded context~~ — superseded by ADR-032 | Build |
| [032](#adr-032--one-monorepo-deployable-locally-and-to-aws) | One monorepo: one-command local run (Docker Compose) and AWS deployment (Terraform + GitHub Actions) | Build |

---

## How the case-study trade-offs are handled

| Case-study trade-off | Our response | ADRs |
|---|---|---|
| "Supports engagement and cross-team visibility, but requires careful permission boundaries" | Teams are hierarchy nodes; access is granted per node and subtree; managers see aggregates only, with k-anonymity and complementary suppression; individual leaderboards are opt-in with aliases; an authorization-matrix suite and privacy suites gate every release | 003, 004, 006, 020 |
| "Reusable web components make it easier to share UI patterns, but design tokens must be governed centrally" | Frontend concern (tokens owned by the frontend platform). Backend contribution: one consistent shape for lists, filters, errors and pagination across all services, and an OpenAPI-generated TypeScript client, so shared components (leaderboard table, trend chart, progress ring) bind to one contract | 029 |
| "Private networking and role separation improve compliance, but increase infrastructure complexity" | Complexity is packaged once in Terraform modules (`network`, `ecs-service` encodes SG + IAM + logs + alarms per service); VPC endpoints instead of NAT for AWS APIs; per-service IAM roles and DB users generated by the module; dev uses a slimmer network to save cost | 008, 009, 010, 024, 028 |

---

## ADR-001 — Service decomposition

**Context.** The case study defines six services (Identity, Habit, Challenge, Event Tracking, Insight, Notification). Stakeholders added an Organization → BU → Account → Project → Employee → Role hierarchy. Expected load is modest (design point: 500 req/s peak, 100 events/s).

**Decision.** Build the six services as independently deployable Spring Boot applications, plus `web-bff` (ADR-005). The organization hierarchy is a separate **module** inside `identity-service` (own packages, ArchUnit-enforced boundary), not a seventh service.

**Alternatives.**
- *Modular monolith (Spring Modulith).* Cheapest to build and run for this load. Rejected because the case study deliberately exercises microservice boundaries, Event Tracking must scale independently at peak, and teams want independent releases.
- *Separate Org service.* Rejected: tokens need org and grant data at issuance, which would add a synchronous hop to every login and refresh; hierarchy and identity change together.

**Trade-offs.** ➕ Clear ownership, independent scaling and deploys, failure isolation. ➖ Seven services + four Lambdas is real operational overhead for the load; mitigated by shared starters, one service template, distributed tracing and one Terraform `ecs-service` module. ➖ `identity-service` is larger; module boundaries allow a later split.

**Revisit when.** The team is smaller than four engineers, or traffic stays below ~50 req/s for six months — then merge read-side services.

---

## ADR-002 — Organization hierarchy persistence

**Context.** Four fixed levels (ORG → BU → ACCOUNT → PROJECT). Memberships and role grants must reference a node at any level with real foreign keys. Subtree checks happen on almost every manager request; moves are rare.

**Decision.** A supertype table `org_node` (adjacency `parent_id` + materialized `path`) with typed extension tables `business_unit`, `account`, `project` (Hibernate `JOINED` inheritance). Level rules are enforced **in the database** with a composite FK `(parent_id, parent_type) → org_node(id, node_type)` plus a `CHECK`. `path` is indexed with `text_pattern_ops` for prefix queries. A move rewrites the subtree's paths in one transaction and emits `OrgNodeMoved`.

**Alternatives.**
- *Unrelated table per level.* No common FK target → polymorphic references without integrity.
- *Closure table.* Supports arbitrary depth, but more writes and storage; unnecessary for a fixed depth.
- *`ltree`.* Fast, but an extension dependency and label-charset limits with UUIDs.
- *Nested sets.* Expensive writes.

**Trade-offs.** ➕ Integrity in the DB, constant-time scope checks by prefix, simple SQL. ➖ A move touches every descendant (rare, bounded to thousands of rows). ➖ Typed attributes need a join. ➖ Paths are ~150 characters.

**Revisit when.** Variable-depth structures (sub-projects, programmes) are required → closure table.

---

## ADR-003 — A "team" is a hierarchy node

**Context.** The case study talks about team challenges, team progress and cross-team visibility but never defines a team.

**Decision.** A team is any hierarchy node; Projects by default. A challenge declares a scope node and a `teamLevel` (PROJECT, ACCOUNT or BU). An employee's team is their home node at enrollment time (snapshot).

**Alternatives.** *User-created groups.* Flexible, but a second membership model, more admin, and weaker k-anonymity guarantees. Possible later as "custom groups" with a minimum size of k.

**Trade-offs.** ➕ No extra administration; aggregates line up with organizational reporting. ➖ People working across projects count only for their home node. ➖ Projects smaller than k cannot be scored; challenges can be set at Account level instead.

---

## ADR-004 — Scoped RBAC on the hierarchy

**Context.** Managers must see their part of the organization only, and only in aggregate.

**Decision.** Access roles (`TEAM_LEAD`, `MANAGER`, `WELLNESS_ADMIN`, `ORG_ADMIN`, `SUPPORT_OPS`) are granted **at a node** and cover its subtree; `EMPLOYEE` is implicit. Role → permission mapping is static and versioned in `tp-starter-security`. Grants can expire, can never be self-granted, are audited, and may be **derived** from project roles by rules (flagged `DERIVED`). Tokens carry grants as `ROLE:/path`; services evaluate them locally. Emergency revocation deletes the user's BFF sessions (Spring Session's index by principal), forcing re-authentication.

**Alternatives.** *Flat global roles* — too coarse. *Policy engine (OPA, Cedar / Amazon Verified Permissions)* — expressive but another component and a call per decision; not needed for v1. *Per-resource ACLs* — heavy to administer.

**Trade-offs.** ➕ Fast (no lookup per request), simple, exhaustively testable (authorization matrix). ➖ Permission-mapping changes need a deploy. ➖ Ordinary revocations take effect within the 10-minute token lifetime.

**Revisit when.** Rules become attribute-heavy (location, employment type) → evaluate Cedar / Verified Permissions.

---

## ADR-005 — Authentication: Authorization Server in identity-service, browser access through a BFF

**Context.** The case study puts employee login in the Identity Service. The SvelteKit app is static on S3/CloudFront (no server rendering). The company has a corporate IdP (see the amendments: TeamPulse ended up with its own email + password login and no federation). Spring Authorization Server does not issue refresh tokens to public (browser) clients and recommends the backend-for-frontend pattern instead.

**Decision.**
- `identity-service` embeds the **Spring Security 7 Authorization Server** module. Authentication was first delegated to the corporate IdP with JIT linking to provisioned employees; it is now email + password on its own login page (amendments below).
- **`web-bff`** (Spring Cloud Gateway Server Web MVC) is the only OAuth client used by browsers: a confidential client with authorization code + PKCE and refresh-token rotation. Tokens stay server-side; the browser holds an HttpOnly, `Secure`, `SameSite=Strict` `__Host-` session cookie; CSRF via cookie-to-header.
- Access tokens are 10-minute JWTs with `org`, `home`, `grants`, `tz`; services validate them locally against cached JWKS. Service-to-service calls use client-credentials tokens with `internal:*` scopes.

**Alternatives.**
- *Amazon Cognito* federated to the corporate IdP, with a pre-token-generation Lambda reading a grants projection. Managed, issues refresh tokens to SPAs, but tokens live in browser JavaScript, claims enrichment needs a projection + trigger, per-MAU cost, less control. **Strong runner-up.**
- *Keycloak.* Feature-rich, but another product to run and patch with a non-Spring extension model.
- *SPA as a public PKCE client without refresh tokens.* Frequent full redirects; tokens in JavaScript.
- *Opaque tokens + introspection.* A central call on every request.

**Trade-offs.** ➕ Tokens never reach JavaScript (XSS cannot exfiltrate them). ➕ Standards-based, Spring-native, claims come straight from the system of record. ➖ We own a security-critical component (patching, key rotation, pen testing). ➖ BFF and identity sit on the critical path (≥ 3 tasks each, multi-AZ). ➖ A session store (`bff_db`) is required.

**Revisit when.** Security policy mandates a managed IdP for token issuance, or operating costs exceed Cognito's → switch to the Cognito alternative (services are unaffected: they only validate JWTs).

**Amendment (2026-11-29): email + password sign-in.** TeamPulse is used by business users who may not all have corporate SSO.
- *Login page.* `identity-service` now has its own login page (`/auth/login`): work email + password. The OAuth flow is unchanged: the BFF still runs authorization code + PKCE, and the SPA and BFF never see a password.
- *Storage.* Passwords are stored as bcrypt hashes in `employee_credential`.
- *Lockout.* After 5 failed attempts the account is locked for 15 minutes.
- *No account probing.* Wrong password, unknown email, leaver and "no password set" give the same answer and take the same time.
- *Password policy.* At least 10 characters with a letter and a digit, and not derived from the email.
- *Password management.* Admins set or reset passwords, and each person can change their own. Every change is audited without the secret.
- *SSO was optional at first* (`teampulse.auth.sso.*`); it was removed on the same day, see the second amendment.
- *Local development.* The local stack no longer needs a mock IdP. The trade-off: TeamPulse now owns credential storage, which adds password-reset support and breach exposure, so pen tests must cover the login page.
- *Later.* Self-service reset by email and MFA (TOTP or WebAuthn, both supported by Spring Security factors) are the next steps.

**Amendment 2 (2026-11-29): SSO removed.** Corporate SSO federation is not required, so it was taken out rather than kept switched off.
- *One sign-in method.* Email + password on `/auth/login` is the only way in. The login page has no SSO button and no "not provisioned" page.
- *Code and schema.* The OAuth2 client dependency, the IdP registration, JIT linking (`EmployeeLinkingService`) and `employee.idp_subject` are gone. Migration `008-drop-idp-subject` drops the column.
- *Deployment.* The `sso_enabled` / `idp_issuer_uri` Terraform variables and the `idp-client` secret are removed.
- *Unchanged.* The BFF still runs authorization code + PKCE against identity-service, so services and the SPA are unaffected. Adding a corporate IdP later would mean restoring `oauth2Login` on the login chain plus an employee link.

---

## ADR-006 — Privacy model (P1–P5) and k-anonymity

**Context.** The business goal is explicit: no broad exposure of personal data. Managers must see trends, not people.

**Decision.** P1 owner-only personal data (foreign IDs → 404); P2 every shared figure needs ≥ k = 5 distinct contributors, with complementary suppression for child breakdowns and no drill-down below Project; P3 individual leaderboards are opt-in with an alias (sparse index); P4 sensitive activity types never leave personal scope; P5 no endpoint returns other employees' wellness rows. Participant counting uses HMAC-hashed markers.

**Alternatives.** *Differential privacy noise* — stronger guarantees but confusing numbers in small organizations. *Manager access with employee consent* — rejected due to the power imbalance in employment.

**Trade-offs.** ➕ Strong, explainable guarantees that can be tested. ➖ Small teams see "not enough participants". ➖ Some analytics questions cannot be answered. ➖ Complementary suppression hides extra cells.

**Revisit when.** The privacy office reviews the DPIA, or datasets are exported outside the platform (then consider differential privacy).

---

## ADR-007 — Multi-organization readiness

**Context.** The hierarchy's root is "Organization"; one company today, possibly several legal entities later.

**Decision.** Every table carries `org_id`, enforced by Hibernate's `@TenantId` discriminator with the tenant resolved from the token; DynamoDB keys and events carry `orgId`; single deployment.

**Alternatives.** *Schema- or database-per-tenant* — strongest isolation, N× migrations; overkill. *No tenant column* — cheapest now, an expensive migration later.

**Trade-offs.** ➕ Near-zero cost now, future-proof. ➖ Logical isolation only. ➖ Cross-org admin tooling must bypass the discriminator explicitly (separate, audited code path).

---

## ADR-008 — Container platform: ECS on Fargate (Kubernetes not required)

**Context.** The case study specifies ECS with Auto Scaling. The requested stack lists Kubernetes "if required". The case study mentions ConfigMaps.

**Decision.** Amazon ECS on Fargate for all services. Kubernetes is **not required** for v1. Portability is preserved: 12-factor configuration, Actuator liveness/readiness probes, graceful shutdown, no orchestrator-specific code. "ConfigMaps" map to task-definition environment variables + Parameter Store (ADR-024).

**Alternatives.** *Amazon EKS.* Portable with a rich ecosystem (Helm, operators, HPA/KEDA, mesh), but control-plane cost and upgrade cadence, node/add-on management, more IAM wiring and a steeper learning curve — benefits not needed for seven services.

**Trade-offs.** ➕ Least operations, IAM per task, built-in blue/green, linear and canary deployments. ➖ Orchestration lock-in to AWS. ➖ Smaller tool ecosystem.

**Revisit when (move to EKS if).** The organization standardizes on Kubernetes; the platform grows past ~25 services; mesh features (mTLS everywhere, fine-grained traffic policy) become mandatory; multi-cloud is required. Migration path: same images, Helm charts, ConfigMaps + External Secrets, readiness probes already in place.

---

## ADR-009 — Edge and ingress

**Context.** The case study asks for S3 hosting with global low-latency distribution and an ALB in public subnets routing to private backends.

**Decision.** Route 53 → **CloudFront** (ACM certificate, AWS WAF, security-headers policy) with two origins: S3 (Origin Access Control) for the SPA, and the ALB for `/api/*`, `/bff/*`, `/auth/*` (no caching). The ALB accepts traffic only from CloudFront (managed prefix list + secret origin header). ALB routes `/auth/*` → `identity-service`, `/api/*` and `/bff/*` → `web-bff`. Internal services are not on the ALB.

**Alternatives.** *API Gateway + VPC link* — managed throttling, but duplicates BFF features and adds cost and hard timeouts. *ALB path routing straight to each service* (case-study literal) — only works with tokens in the browser; rejected with ADR-005. *S3 website hosting alone* — no HTTPS on a custom domain, no edge caching.

**Trade-offs.** ➕ One origin (no CORS, first-party cookies), WAF at the edge, the smallest public surface. ➖ An extra hop through the BFF (~1–3 ms). ➖ More CloudFront configuration (behaviours, cache and origin-request policies).

---

## ADR-010 — Service-to-service communication

**Context.** Microservices fail together when they call each other synchronously on hot paths.

**Decision.** Only three kinds of synchronous calls: BFF → services and `event-tracking` → `habit` on a projection miss (the identity → corporate IdP call went with SSO, ADR-005 amendment 2). Everything else uses local projections built from events. ECS **Service Connect** provides discovery, client-side load balancing and connection metrics. Internal APIs require client-credentials tokens; user-context calls relay the user token.

**Alternatives.** *Internal ALB per service* — cost and an extra hop. *Cloud Map DNS only* — no client-side load balancing or connection metrics. *Full service mesh* — not needed at this size.

**Trade-offs.** ➕ Fewer runtime dependencies, lower latency, independent failure. ➖ Projections are eventually consistent (lag is monitored) and add consumer code.

---

## ADR-011 — Relational database topology

**Context.** Several services need transactions and relational integrity; cost matters.

**Decision.** Amazon RDS for **PostgreSQL 18**, Multi-AZ, in the data subnets; **one logical database per service** with two users each (`*_migrator` for DDL, `*_app` for DML), on one instance to start; storage autoscaling; PITR 14 days; snapshots copied to a second region; per-role connection limits and statement timeouts.

**Alternatives.** *Instance per service* — strong isolation at ~6× cost. *Aurora PostgreSQL* — faster failover, higher cost; upgrade path. *Multi-AZ DB cluster* (two readable standbys) — faster failover; upgrade path. *Shared schema* — breaks ownership.

**Trade-offs.** ➕ Cost-effective with enforced logical isolation. ➖ Shared blast radius and noisy neighbours (mitigated by per-role limits, timeouts, per-database monitoring). ➖ Multi-AZ instance failover takes one to two minutes.

**Revisit when.** One service needs > 40 % of the instance or its own maintenance window → move it to its own instance.

---

## ADR-012 — Persistence conventions

**Decision.** Spring Data JPA + Hibernate 7; `ddl-auto=validate`; open-session-in-view off; LAZY associations, no `@ManyToMany` (explicit join entities); DTO/record projections for reads; `@Version` optimistic locking surfaced as 412/409; UUIDv7 identifiers generated in the application (PostgreSQL 18 `uuidv7()` as a column default for scripted inserts); enums as strings; `timestamptz` ↔ `Instant`; batched writes; no second-level cache (Caffeine at service level where useful); `JdbcClient` allowed for set-based statements (e.g. subtree path rewrite).

**Alternatives.** *Spring Data JDBC* — simpler, no lazy-loading surprises; JPA chosen for `@TenantId`, inheritance mapping and team familiarity. *jOOQ / MyBatis* — good SQL control, more code for CRUD.

**Trade-offs.** ➕ Productivity and maturity. ➖ N+1 and lazy-loading pitfalls, mitigated by query-count assertions and `fail_on_pagination_over_collection_fetch`. ➖ UUID keys are larger than `bigint` (accepted for global uniqueness and event IDs).

---

## ADR-013 — Schema migrations with Liquibase

**Decision.** Liquibase **formatted-SQL** changesets with explicit rollbacks, one changelog per service. Migrations run as a **one-off ECS task** (same image, `migrate` profile, migrator credentials) before each deployment; application tasks run with Liquibase disabled and `ddl-auto=validate`. Zero-downtime changes follow **expand/contract** over three releases; large indexes use `CREATE INDEX CONCURRENTLY` in non-transactional changesets. CI runs update → rollback → update on every PR.

**Alternatives.** *Run on application start-up* (Spring Boot default) — tasks contend for the lock, the app user needs DDL rights, and a failure is discovered mid-rollout. *Flyway* — simpler; undo migrations are not in its free edition.

**Trade-offs.** ➕ Least privilege; failures happen before any traffic shift; auditable. ➖ An extra pipeline step and expand/contract discipline.

---

## ADR-014 — DynamoDB usage

**Context.** The case study puts event-driven, high-throughput access patterns and aggregated analytics in DynamoDB.

**Decision.** One table per bounded context — `tp-streaks`, `tp-challenge`, `tp-insights` — single-table design inside each. Written only by that context's Lambdas, read by that context's service. On-demand capacity, PITR, KMS CMK, TTL for markers, deletion protection.

**Alternatives.** *Everything in PostgreSQL* — would handle the load, but Lambdas would need RDS connections (RDS Proxy) and the case study prescribes DynamoDB. *One global table* — couples contexts. *Redis sorted sets for leaderboards* — ideal structure, but another store.

**Trade-offs.** ➕ No connection management, natural for Lambda, cheap at low volume. ➖ Access patterns must be designed up front; no ad-hoc queries (analytics limited to pre-computed rollups). ➖ Team counters can become hot keys (watched; write-sharding plan in Backend.md §16).

---

## ADR-015 — Messaging topology

**Decision.** One custom bus `teampulse-bus`. Each consumer has its **own SQS queue and DLQ**, subscribed through rules declared once in `infra/events/routing.yaml` (used by Terraform and the local router). Archive retained 35 days for operational replay. KMS encryption. At-least-once delivery; no ordering assumed.

**Alternatives.** *EventBridge → Lambda directly* — simpler, but limited retry control, no back-pressure and no queue-depth signal. *SNS + SQS fan-out* — similar, weaker content-based routing, no archive. *Amazon MSK (Kafka)* — ordering and long replay, heavy for this scale. *EventBridge Pipes* — useful later for enrichment.

**Trade-offs.** ➕ Decoupled, buffered, observable, replayable. ➖ An extra hop (tens of ms) and more resources (managed by one Terraform module).

---

## ADR-016 — Transactional outbox

**Context.** Case-study steps 3 and 4: the activity is stored in RDS, then published. Two separate writes lose events on a crash.

**Decision.** Each producer writes an `outbox` row in the same transaction as its business change. An in-service relay polls every 250 ms with `FOR UPDATE SKIP LOCKED`, publishes with `PutEvents` in batches of 10, retries failed entries with backoff, alarms when the oldest pending row is > 60 s, and deletes published rows after 7 days.

**Alternatives.** *Dual write* — loses events. *CDC with Debezium* — no polling, but Kafka Connect infrastructure. *Spring Modulith event publication registry with externalization* — attractive, but its adapters target Kafka/AMQP/JMS/SQS/SNS rather than EventBridge; revisit. *DynamoDB Streams* — only for DynamoDB writers.

**Trade-offs.** ➕ No lost events; simple and testable. ➖ Up to ~250 ms extra latency; duplicates possible (consumers are idempotent); table growth managed by cleanup.

---

## ADR-017 — Event contracts and versioning

**Decision.** Our envelope lives in the EventBridge `detail`: `eventId` (UUIDv7), `type`, `version`, `occurredAt`, `orgId`, `producer`, `traceparent`, `data`. `detail-type` = `Name.vN`. JSON Schemas are versioned in `tp-event-contracts`; additive changes only within a major version; breaking changes publish `.v(N+1)` in parallel until consumers migrate. Events carry the state consumers need (**event-carried state transfer**), including the **org-path snapshot** and habit-target snapshot.

**Alternatives.** *EventBridge Schema Registry* — discovery and bindings; may complement the repo schemas. *Avro/Protobuf* — compact with strict evolution rules, but tooling friction with EventBridge's JSON. *Thin events + callbacks* — coupling and load on producers.

**Trade-offs.** ➕ Self-contained events; consumers are independent of producer availability. ➖ Payload duplication. ➖ Personal data travels in events (encrypted, retention-limited, IAM-restricted).

---

## ADR-018 — Lambda design

**Context.** The case study assigns streaks, badges and challenge-progress triggering to Lambda.

**Decision.** Java 25 managed runtime with **SnapStart**; Powertools for logging, metrics and tracing; **no Spring** (cold start); SQS event source mappings with batch size 10, partial batch failure reporting and maximum concurrency; **not VPC-attached** (they only call DynamoDB and EventBridge over IAM-authenticated TLS endpoints). Idempotency uses a conditional marker **inside the same `TransactWriteItems`** as the business update — Powertools' idempotency utility is not used for counters because it is not transactional with our writes. Each function belongs to one bounded context and writes only that context's table.

**Alternatives.** *ECS consumers for all processing* — one programming model and no cold starts; the case study prescribes Lambda. *Spring Cloud Function on Lambda* — DI consistency, heavier start-up. *GraalVM native images* — fastest start, complex builds. *VPC-attached functions* — private paths through endpoints, more configuration.

**Trade-offs.** ➕ Scale to zero, isolation, per-function IAM. ➖ Two programming models (Spring services vs plain-Java functions). ➖ SnapStart caveats (no credentials, randomness or timestamps captured at init). ➖ Traffic to AWS APIs leaves the VPC (still TLS + IAM); attach to the VPC if policy requires.

---

## ADR-019 — Resilience patterns and library

**Decision.** **Resilience4j** through Spring Cloud Circuit Breaker (programmatic `CircuitBreakerFactory` + property-based configs) in services, and Spring Cloud Gateway route filters in the BFF. Decorator order: Retry ( CircuitBreaker ( RateLimiter ( TimeLimiter ( Bulkhead ( call ))))). Defaults in Backend.md §9.2. Retries only for idempotent operations, with jitter, never stacked with AWS SDK retries. Spring Framework 7's built-in `@Retryable` / `@ConcurrencyLimit` are allowed for in-process cases (e.g. optimistic-lock retry) but not for remote calls, so remote-call metrics and configuration stay uniform.

**Alternatives.** *Spring Retry* — superseded by Spring Framework 7's core resilience features. *Failsafe* — good library, smaller Spring integration. *Mesh-level retries* — no mesh.

**Trade-offs.** ➕ One set of metrics, dashboards and configuration. ➖ Misconfigured retries amplify load (mitigated by budgets, jitter and idempotency rules). ➖ Resilience4j's own Boot 4 starter maturity must be checked at implementation; the Spring Cloud abstraction insulates services from that.

---

## ADR-020 — Leaderboard scoring

**Decision.** Team score = team points ÷ enrolled members (per capita), shown with participation rate. Teams with fewer than k enrolled members are not ranked. A per-participant daily cap applies. Metrics: `SUM_QUANTITY`, `ACTIVE_DAYS`, `COUNT_EVENTS`. Ties break on participation rate, then on the earliest time the score was reached.

**Alternatives.** *Raw totals* — the largest team always wins. *Median per member* — robust but hard to maintain incrementally. *Top-N contributors* — rewards a few athletes and hints at individuals.

**Trade-offs.** ➕ Fair across team sizes, rewards participation. ➖ Per-capita scoring can encourage not enrolling inactive colleagues — participation rate is displayed alongside, and a participation multiplier can be enabled per challenge.

---

## ADR-021 — Scheduling

**Decision.** EventBridge Scheduler recurring schedules send ticks to SQS: `notification-service` every 15 minutes (reminders), `challenge-service` hourly (close-out). Services compute due work from their own data; processing is idempotent per (item, slot).

**Alternatives.** *One schedule per user and habit* — precise, but hundreds of thousands of schedules to keep in sync. *`@Scheduled` + ShedLock* — simple, but leader election via a DB lock, less visible, tied to task lifecycle.

**Trade-offs.** ➕ Visible, retried, DLQ-backed, no leader election. ➖ 15-minute reminder granularity (acceptable); load spikes at slot boundaries (spread with jitter inside the slot).

---

## ADR-022 — Notification channels

**Decision.** v1: in-app inbox + email through **Amazon SES** (dedicated sending domain with DKIM/SPF/DMARC, configuration set, bounce/complaint suppression list). Later: Microsoft Teams/Slack webhooks behind a feature flag, with allow-listed hosts and Spring Boot 4.1's HTTP-client SSRF filter; web push after the SPA gains a service worker. Quiet hours and digest preferences from day one.

**Alternatives.** *SNS email* — no templating or sender control. *Third-party email provider* — another vendor and data processor.

**Trade-offs.** ➕ Low cost, AWS-native, keeps data in the account. ➖ SES production-access request and sender-reputation management. ➖ Email can feel noisy (quiet hours, digests, per-type opt-out).

---

## ADR-023 — Observability

**Decision.** CloudWatch is the single pane (as the case study asks): JSON logs; Micrometer + OpenTelemetry → ADOT collector sidecar → CloudWatch metrics and X-Ray traces; `traceparent` propagated through event envelopes; Powertools in Lambdas; Container Insights; the alarm catalog in Backend.md §9.3 with a runbook per alarm; SLO burn-rate alerts.

**Alternatives.** *Amazon Managed Prometheus + Grafana* — better dashboards, more services. *Commercial APM* — cost and data egress. OpenTelemetry keeps both options open.

**Trade-offs.** ➕ Native alarms, IAM and no extra vendor. ➖ CloudWatch dashboards and queries are less ergonomic than Grafana. ➖ Custom-metric cost — cardinality is controlled (never employee IDs as labels).

---

## ADR-024 — Configuration and secrets

**Decision.** Static per-environment config as task-definition environment variables (the ECS equivalent of ConfigMaps); runtime-tunable config and simple flags in SSM Parameter Store via Spring Cloud AWS with reload; secrets in **Secrets Manager** with rotation (RDS app users via alternating-user rotation, token-signing keys quarterly) and the AWS Advanced JDBC Wrapper's Secrets Manager plugin so connections survive rotation. Images contain no config or secrets.

**Alternatives.** *AWS AppConfig* for flags — gradual rollouts and validators; adopt when needed. *HashiCorp Vault* — another system to run. *Plain environment secrets* — leak risk via task-definition reads.

**Trade-offs.** ➕ Auditable access, rotation, no secrets in artifacts. ➖ Start-up dependency on Secrets Manager (reached through a VPC endpoint; values cached). ➖ Per-secret and per-call cost.

---

## ADR-025 — Build and runtime baseline

**Decision.** **Java 25 LTS** (virtual threads without `synchronized` pinning, improved AOT caching); **Spring Boot 4.1.x**, upgrading to 4.2 after GA plus its first patch; **Spring Cloud 2025.1.x** (≥ 2025.1.2 for Boot 4.1); **Spring Cloud AWS 4.0.x**; Maven multi-module monorepo with BOM-managed versions; Renovate for updates.

**Alternatives.** *Java 21* — older LTS; Java 25 chosen for JEP 491 and start-up improvements, and it is supported on Lambda with SnapStart. *Gradle* — faster incremental builds and a build cache; Maven chosen for ubiquity and simpler onboarding. *Polyrepo* — independent pipelines, but cross-cutting changes and shared starters are harder.

**Trade-offs.** ➕ Current LTS with a long support window. ➖ Some third-party libraries lag Boot 4 / Jackson 3 → prefer Spring-managed integrations. ➖ Monorepo needs path-filtered CI to stay fast.

---

## ADR-026 — Container image strategy

**Decision.** Multi-stage Dockerfile; Spring Boot `jarmode=tools` layered extraction (dependency layers cached separately from application code); Eclipse Temurin 25 JRE base pinned by digest; non-root UID 10001; read-only root filesystem with a writable `/tmp` volume; ADOT sidecar; optional Java 25 AOT cache training in P7.

**Alternatives.** *Cloud Native Buildpacks* (`spring-boot:build-image`) — good defaults, less control over the base image. *Jib* — fast, daemonless, less flexible for AOT training. *Distroless* — smaller attack surface, harder debugging.

**Trade-offs.** ➕ Explicit, reproducible, small incremental layers. ➖ We own Dockerfile and base-image updates (Renovate tracks the digest).

---

## ADR-027 — Test strategy and AWS emulation

**Context.** LocalStack moved to a single image that requires an auth token in March 2026, and its community edition is no longer maintained.

**Decision.** Testcontainers 2.x with PostgreSQL 18, **DynamoDB Local** (official AWS image), **ElasticMQ** (SQS-compatible), Toxiproxy and WireMock (no mock IdP: sign-in is identity-service's own email + password login). AWS-specific adapters sit behind ports. EventBridge rules, IAM policies, Scheduler and SES are verified in a **real-AWS integration stage** in the dev account after each deployment. No dependency on LocalStack (a licensed CI token can be added later if wanted).

**Alternatives.** *LocalStack with an auth token* — broad coverage; licensing and CI token management. *Community forks* — unproven. *Mocks only* — miss wiring bugs.

**Trade-offs.** ➕ Free, stable, fast feedback for most tests. ➖ Rule/IAM wiring is only proven in the dev account (slower feedback; tests use unique prefixes per run to stay isolated).

---

## ADR-028 — Infrastructure as code and delivery

**Decision.** Terraform modules (`network`, `edge`, `ecs-cluster`, `ecs-service`, `rds`, `dynamodb`, `eventing`, `lambda`, `observability`, `ses`) and one stack per environment; S3 backend with native state locking; `plan` on PR, `apply` through the pipeline with approvals. GitHub Actions authenticates to AWS with OIDC. One image per commit, promoted by digest. Migration task before deploy. **ECS built-in canary** (10 % for 10 min, then 100 %) with CloudWatch-alarm rollback; Lambda versions + alias shifting. Terraform ignores task-definition drift (the pipeline owns revisions).

**Alternatives.** *AWS CDK in Java* — same language as the services; larger CloudFormation blast radius and less team familiarity. *CloudFormation/SAM* — AWS-only. *CodePipeline/CodeDeploy* — AWS-native, less flexible. *Jenkins* — self-hosted overhead.

**Trade-offs.** ➕ Widely known, multi-provider. ➖ HCL is another language; state discipline required.

---

## ADR-029 — API conventions

**Decision.** REST/JSON with path versioning (`/api/v1`), RFC 9457 Problem Details, cursor pagination, uniform filter parameters, required `Idempotency-Key` on creating POSTs, `ETag`/`If-Match` for updates, 404 for resources the caller must not know about, code-first OpenAPI (springdoc) committed and diffed in CI, and a generated TypeScript client for the SPA.

**Alternatives.** *GraphQL* — flexible dashboard queries, but per-field authorization and caching complexity. *gRPC* — fine internally, needs proxies for browsers; not needed. *Design-first OpenAPI* — more discipline, slower iteration early on.

**Trade-offs.** ➕ Predictable, cache-friendly, simple per-endpoint authorization. ➖ Dashboards make several calls (mitigated by purpose-built read endpoints; BFF composition can be added later).

---

## ADR-030 — Retention, erasure and replay

**Decision.** Raw activity events 13 months (monthly partitions dropped); personal DynamoDB items 13 months (TTL); aggregates 3 years; notifications 90 days; audit 2 years. An **erasure saga** runs on `EmployeeOffboarded` or withdrawal: every service deletes or anonymises personal data and emits `ErasureCompleted`; identity tracks completion and alarms after 30 days. The EventBridge archive is kept **35 days** for operational replay only; full rebuilds re-emit from `tracking_db`, where erased data no longer exists.

**Alternatives.** *Long archive retention* — easy rebuilds, but individual events cannot be erased from it. *Event sourcing as the system of record* — conflicts with erasure unless crypto-shredding is added.

**Trade-offs.** ➕ Erasure is real and verifiable; storage is bounded. ➖ Rebuilds need a re-emit job and take longer. ➖ Personal year-over-year comparisons stop at 13 months (aggregates remain).

---

## ADR-031 — One repository per bounded context

**Status.** Superseded by ADR-032 (29 Nov 2026). Accepted, 27 Nov 2026. Supersedes the *"Maven multi-module monorepo"* part of ADR-025; every other part of ADR-025 (Java 25, Boot 4.1, Spring Cloud 2025.1, Maven) stands.

**Context.** The team decided to give each microservice its own Git repository so that ownership, access control, CI pipelines and release cadence follow service boundaries. ADR-025 had chosen a monorepo.

**Decision.** Ten repositories:

| Repository | Contents |
|---|---|
| `teampulse-platform` | `tp-parent` (BOMs, plugins, quality gates) and the shared starters/libraries — infrastructure only, never domain logic. Published as versioned Maven artifacts (GitHub Packages) |
| `teampulse-identity-service`, `teampulse-habit-service`, `teampulse-notification-service`, `teampulse-web-bff` | One Spring Boot service each |
| `teampulse-event-tracking-service`, `teampulse-challenge-service`, `teampulse-insight-service` | One **bounded context** each: the service *and* the Lambdas that write its DynamoDB table (ADR-014, ADR-018), plus a small shared key-schema module so writer and reader cannot drift |
| `teampulse-infra` | Terraform modules and environments, and `events/routing.yaml` (the single source of truth for routing) |
| `teampulse-workspace` | Local docker-compose stack, the local event router, build scripts, architecture docs and runbooks |

Lambdas live with the service of their bounded context rather than in separate repositories: they share the table's key schema and change together.

**Alternatives.** *Monorepo* (ADR-025) — atomic cross-cutting changes and one build, but couples release cadence and access. *Repository per deployable* (14 repos) — Lambdas separated from the service that reads their table, which splits one schema across repositories.

**Trade-offs.** ➕ Clear ownership and access control; small, fast pipelines; independent release cadence. ➖ Cross-cutting changes (a starter fix, a new event field) need a platform release and version bumps in consumers — mitigated by Renovate, additive-only event changes (ADR-017) and contract tests. ➖ `routing.yaml` lives in the infra repository: a new subscription is a change in the infra repo plus a handler in the consumer, reviewed together. ➖ Local development needs all repositories side by side (`scripts/build-all.sh` builds them in order).

**Revisit when.** Most changes touch several repositories at once, or the platform release overhead slows delivery noticeably — then return to the monorepo of ADR-025.

---

## ADR-032 — One monorepo, deployable locally and to AWS

**Status.** Accepted, 29 Nov 2026. Supersedes ADR-031. ADR-025 (Java 25, Boot 4.1, Maven) still stands.

**Context.** Two needs drive this. Anyone who downloads TeamPulse should be able to run the whole platform with one command. The same source should also deploy to AWS. With ten repositories (ADR-031), a local run meant cloning all of them side by side and building them in order. A starter change also needed a platform release before services could use it. In practice most changes crossed repositories: a new event field touched the platform, a producer, a consumer and `routing.yaml`.

**Decision.** One Git repository with one Maven reactor:

| Path | Contents |
|---|---|
| `platform/` | `tp-parent` and the shared starters, used from source (no publishing step) |
| `services/<context>/` | One bounded context each: the service and, where there are any, its Lambdas (ADR-014, ADR-018) |
| `web/` | SvelteKit SPA |
| `deployment/local/` | Docker Compose stack, nginx gateway (CloudFront + ALB stand-in), local event router, seed and smoke-test scripts, `start.sh` / `start.ps1` |
| `deployment/aws/` | Terraform: `bootstrap/` (once per account), modules, `stacks/teampulse`, `envs/{dev,staging,prod}`, `events/routing.yaml` |
| `docs/` | Architecture, local and AWS deployment guides, ADRs, runbooks |
| `.github/workflows/` | `ci.yml` (path-filtered checks; on `main`, build and publish one image per service and one jar per Lambda tagged with the commit SHA) and `release.yml` (deploy one commit to one environment) |

Services stay **independently deployable**. Each has its own image, ECS service, database and migrations. Each Lambda has its own versioned artifact and `live` alias. A release still deploys per artifact, in a fixed order: secrets, DB bootstrap, migrations, services, then Lambda aliases and the SPA. Event contracts still evolve additively only (ADR-017), so old and new versions run side by side during a release.

Local and AWS run the **same images and configuration**. Only environment variables differ: endpoints, issuer and secrets. Every setting defaults to the local value, and Terraform injects the AWS ones. The local gateway serves the same single origin and the same CSP as CloudFront. The local router reads the same `routing.yaml` as Terraform, so routing cannot drift.

**Alternatives.** *Keep ten repositories* (ADR-031): clear per-repository access, but no one-command local run, plus release overhead for every shared change. *Monorepo with a single deployable* (a modular monolith): simplest to run, but it gives up the per-context scaling and isolation the case study asks for.

**Trade-offs.**
- ➕ One clone, one build, one-command local run.
- ➕ Atomic cross-cutting changes, tested together in one pull request.
- ➕ `routing.yaml` sits next to the handlers that consume it.
- ➖ Access control is coarser. Mitigation: CODEOWNERS per directory and required reviews.
- ➖ CI must not rebuild everything for every change. Mitigation: path filters on pull requests; a full build only on `main`.
- ➖ A shared-starter change now affects every service at once. Mitigation: the reactor runs every service's tests in the same pull request.

**Revisit when.** Separate teams need separate access or release processes, or the reactor build becomes too slow even with path filters and build caching.

---

## ADR template

```markdown
## ADR-0NN — <decision title>

**Context.** What forces are at play; what the case study or stakeholders require.
**Decision.** What we will do, stated in one or two paragraphs.
**Alternatives.** Options considered and why they were not chosen.
**Trade-offs.** ➕ benefits · ➖ costs, risks and mitigations.
**Revisit when.** Concrete triggers that would reopen the decision.
```

Review cadence: ADRs are reviewed at every phase gate (Backend.md §12). New ADRs are proposed in a PR alongside the code or document change that needs them.
