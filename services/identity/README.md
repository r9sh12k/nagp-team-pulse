# services/identity

Who people are, where they sit in the organization and what they may see (Backend.md §5.2, Phase 1).

## Responsibilities

- **Sign-in** — Spring Security 7 Authorization Server under `/auth` with its own login page (`/auth/login`).
  People sign in with their work email and password, stored as bcrypt hashes. After 5 wrong attempts the
  account is locked for 15 minutes, and the error message never says whether an account exists.
  Admins set or reset passwords, and people change their own. Email + password is the only sign-in
  method. Unknown users and leavers are rejected;
  employees are never created by signing in.
- **Tokens** — 10-minute JWTs with `org`, `home`, `grants`, `tz` claims, signed with rotating keys from
  Secrets Manager. `web-bff` is the only browser client (code + PKCE + refresh rotation); services use
  client credentials with `internal:*` scopes.
- **Hierarchy** — Org → BU → Account → Project (`org_node` + typed tables, materialized paths, level
  rules enforced by the database), moves with subtree path rewrite, archive with cascade.
- **Employees** — CRUD, effective-dated home memberships, HRIS CSV import, offboarding.
- **Access** — scoped role grants (never self-granted, expiring, audited), audit trail.
- **Erasure tracker** — follows `ErasureCompleted` from every service; alarms after 30 days.

## API

| Method & path | Who |
|---|---|
| `GET /api/v1/me` | self |
| `POST /api/v1/me/password` (current + new password) | self |
| `PUT /api/v1/employees/{id}/password` (set or reset, never your own) | ORG_ADMIN |
| `GET /api/v1/org/tree`, `GET /api/v1/org/nodes/{id}` | authenticated |
| `POST /api/v1/org/nodes`, `PATCH …/{id}`, `POST …/{id}/move`, `POST …/{id}/archive` | ORG_ADMIN |
| `GET/POST /api/v1/employees`, `GET/PATCH …/{id}`, `PUT …/{id}/primary-membership`, `POST …/{id}/offboard` | ORG_ADMIN |
| `POST /api/v1/employee-imports`, `GET …/{jobId}` | ORG_ADMIN |
| `GET /api/v1/roles`, `GET/POST /api/v1/role-assignments`, `DELETE …/{id}` | ORG_ADMIN |
| `GET /api/v1/audit-events` | ORG_ADMIN |
| `/auth/oauth2/*`, `/auth/login`, `/auth/userinfo` | Authorization Server |
| `GET /internal/v1/org/nodes/{id}` | `internal:org.read` |

## Events

Publishes `OrgNode{Created,Updated,Moved,Archived}`, `Employee{Onboarded,Updated,Moved,Offboarded}`,
`RoleGrantsChanged`. Consumes `ErasureCompleted`.

## Code layout (hexagonal-lite, enforced by ArchUnit)

`api/` controllers · `application/` use cases · `domain/` entities and rules · `infrastructure/`
persistence, Authorization Server wiring, bootstrap, messaging.

## Run

```bash
# from the repository root
./mvnw -pl services/identity -am verify      # this context's tests (Testcontainers tests need Docker)
docker compose -f deployment/local/docker-compose.yml up -d --build identity   # run the change in the local stack
```

Profile `migrate` runs Liquibase with the migrator user and exits (pre-deploy ECS task, ADR-013).
`teampulse.bootstrap.enabled=true` creates the first organization and ORG_ADMIN on an empty database.
