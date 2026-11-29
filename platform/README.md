# platform

Shared build configuration and infrastructure libraries for every TeamPulse service. The platform
carries **infrastructure only, never domain logic**, so services stay independently deployable
(Backend.md §10.1, ADR-032).

## Modules

| Module | Purpose |
|---|---|
| `tp-parent` | Parent POM: Java 25, Spring Boot 4.1, Spring Cloud 2025.1, Spring Cloud AWS, AWS SDK v2 BOMs; JaCoCo; `coverage-gate` profile (≥ 80 % on `domain` + `application`) |
| `tp-event-contracts` | Event payload records (`IdentityEvents`, `HabitEvents`, `TrackingEvents`, `ChallengeEvents`), `EventEnvelope`, `EventTypes`, `OrgPaths`, `UuidV7`, and `EventCodec` — the one wire format used by services, Lambdas and the local router |
| `tp-starter-web` | RFC 9457 Problem Details for every error (`ApiException` hierarchy), correlation ids, cursor pagination (`PageQuery`, `CursorPage`), `DateRange`/`TextQuery` filters, ETag helpers |
| `tp-starter-security` | OAuth2 resource-server defaults, `Grant`/`Role`/`Permission` model, `@authz` evaluator for scoped RBAC, `/internal/**` restricted to service clients, Problem Details for 401/403 |
| `tp-starter-persistence` | `BaseEntity` (UUIDv7 id, `@TenantId` org_id, `@Version`, timestamps), tenant resolver + `TenantContext`, `KeysetPaging`, `IdempotencyStore`, migrate-and-exit task support |
| `tp-starter-messaging` | Transactional outbox (`OutboxWriter`, `OutboxRelay` with `SKIP LOCKED` + backoff + lag metrics), EventBridge publisher, SQS consumer dispatcher with `processed_message` de-duplication, `EventHandler.of(...)`, optional `node_ref` org-node projection |
| `tp-starter-observability` | Platform runtime defaults (virtual threads, graceful shutdown, JPA conventions, management port 8081, ECS JSON logs, OTLP export) as lowest-precedence properties |
| `tp-lambda-support` | SQS batch handler with partial-failure reporting, deterministic derived event ids, DynamoDB transactional idempotency markers, AWS client factory |
| `tp-test-support` | PostgreSQL 18 Testcontainers config, `TestJwts` (tokens shaped like identity's), shared ArchUnit rules |

Shared Liquibase changelogs ship inside the starters (`classpath:db/changelog/platform/*.sql`: outbox,
processed_message, idempotency_key, node_ref) and are included by each service's master changelog.

## Build

The platform is part of the monorepo's Maven reactor, so services use it straight from source — no publishing
step. From the repository root:

```bash
./mvnw -pl platform -am verify      # the platform alone
./mvnw verify                       # everything that depends on it too
```

A starter change is built and tested together with every service in the same pull request.
Event contracts still evolve additively within a major version (ADR-017): services and Lambdas deploy
independently, so old and new versions run side by side during a release.
