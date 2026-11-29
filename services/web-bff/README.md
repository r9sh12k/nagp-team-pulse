# services/web-bff

The browser-facing backend-for-frontend (Backend.md §5.1, ADR-005, ADR-009). The SvelteKit SPA talks
only to this service; access and refresh tokens never reach JavaScript.

## What it does

- OIDC login against identity-service as a confidential client (code + PKCE, refresh rotation); tokens
  live in the server-side session (Spring Session JDBC, `bff_db`).
- Session cookie `__Host-tp_session` — Secure, HttpOnly, SameSite=Strict; idle 30 min.
- CSRF with cookie-to-header (`XSRF-TOKEN` cookie → `X-XSRF-TOKEN` header).
- Relays `/api/**` to the owning service (route table in `RouteTable`) with `Authorization: Bearer`,
  strips the `Cookie` header, retries idempotent GETs, opens a circuit breaker per service with a
  Problem Details 503 fallback, and limits writes to 60/min per user (429 + `Retry-After`).
- `/internal/**` is never routed.

## Endpoints

`GET /bff/login` (start login) · `POST /bff/logout` (RP-initiated logout) ·
`GET /bff/me` (profile + grants for role-based navigation + CSRF token) · `/api/**` (relay).

## Run

```bash
# from the repository root
./mvnw -pl services/web-bff -am verify      # this context's tests (Testcontainers tests need Docker)
docker compose -f deployment/local/docker-compose.yml up -d --build web-bff   # run the change in the local stack
```

Locally the cookie is named `tp_session` without `Secure` because browsers reject `__Host-` cookies
over plain HTTP.
