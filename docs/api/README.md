# TeamPulse API documentation

TeamPulse exposes one REST API on one origin. The browser, Swagger UI and Postman all call it through **web-bff**,
which owns the session and forwards each `/api/v1/**` call to the owning service with the user's access token.

| What | Where |
|---|---|
| **Swagger UI** (try every endpoint in the browser) | http://localhost:5173/swagger/ while the local stack runs |
| **OpenAPI 3.1 specs**, one per service | [openapi/](openapi/): `web-bff`, `identity`, `habit`, `event-tracking`, `challenge`, `insight`, `notification` |
| **Postman collection** + local environment | [postman/](postman/) |
| **Endpoint reference** (68 endpoints, generated) | [endpoints.md](endpoints.md) |

There is no separate recommendation service: the case study defines six domain services (Identity, Habit,
Challenge, Event Tracking, Insight, Notification), and all of their public endpoints are documented here.

## 1. How a call is authenticated

```mermaid
sequenceDiagram
  participant C as Browser / Swagger / Postman
  participant B as web-bff (/bff, /api)
  participant I as identity-service (/auth)
  participant S as domain service
  C->>B: GET /bff/login
  B-->>C: 302 → /auth/oauth2/authorize (PKCE)
  C->>I: GET /auth/login → POST email + password (+ _csrf)
  I-->>C: 302 back to web-bff with a code
  C->>B: callback → session cookie tp_session (+ XSRF-TOKEN cookie)
  C->>B: GET /api/v1/habits  (cookie)
  B->>S: GET /api/v1/habits  (Authorization: Bearer <JWT>)
  S-->>B: 200 JSON
  B-->>C: 200 JSON
```

- **Reads:** send the session cookie, which browsers and Postman do automatically.
- **Writes (POST, PUT, PATCH, DELETE):** also send `X-XSRF-TOKEN` with the value of the `XSRF-TOKEN` cookie, or the
  `csrfToken` returned by `GET /bff/me`. Without it the BFF answers **403**.
- The browser never sees an access token. Services validate the JWT that web-bff adds.
- Services also expose their spec at `/v3/api-docs` inside the private network. web-bff never routes `/v3/**`, so in
  AWS the specs are not reachable from the internet.

## 2. Conventions

| Topic | Rule |
|---|---|
| Base path | `/api/v1/...` on the public origin (`http://localhost:5173` locally, `https://<domain>` in AWS) |
| Errors | RFC 9457 Problem Details (`application/problem+json`) with `type`, `title`, `status`, `detail`, `traceId`, and `errors[]` for validation |
| Pagination | Cursor based: `?limit=` (default 20, max 100) and `?cursor=` from the previous page's `nextCursor`. Responses are `{ "items": [...], "nextCursor": "..." }`; `nextCursor` is `null` on the last page |
| Concurrency | Updatable resources return an `ETag` (the version, e.g. `"3"`). `PATCH`/`PUT` on them require `If-Match: "3"`: **428** without it, **412** when someone else changed it first |
| Idempotency | `POST /api/v1/activities` and joining a challenge require `Idempotency-Key: <uuid>`. A retry with the same key returns the first result; the same key with a different body answers **422** |
| Privacy | Team analytics answer only for groups of at least 5 people (k-anonymity). Resources outside your scope answer **404**, not 403, so their existence is not revealed |
| Rate limit | 60 writes per minute per user at web-bff → **429** with `Retry-After` |
| Times | ISO-8601. Dates are local dates in the person's timezone; instants are UTC |

## 3. Swagger UI

1. Start the stack: `./deployment/local/start.sh`.
2. Sign in to the app at http://localhost:5173 (for example `admin@teampulse.local` / `TeamPulse@2026`).
3. Open http://localhost:5173/swagger/, pick a service in the top-right dropdown, then **Try it out → Execute**.

Swagger UI is served by the local gateway from the same origin, so it uses your browser session. It adds the
`X-XSRF-TOKEN` header to writes itself. Swagger UI is for local development and is not deployed to AWS; the specs in
[openapi/](openapi/) also work in any OpenAPI tool.

## 4. Postman

1. Import [postman/TeamPulse.postman_collection.json](postman/TeamPulse.postman_collection.json), and optionally the
   environment [postman/TeamPulse-local.postman_environment.json](postman/TeamPulse-local.postman_environment.json).
2. Run the **Sign in** folder: it follows the real login flow and stores the CSRF token. Change the `email`
   variable to act as another demo user; every demo account uses `TeamPulse@2026`.
3. Call any request. Path variables such as `{{id}}` default to a nil UUID (→ 404): paste a real id from a list call.

The collection asserts on every response that there is no server error (5xx) and that the session works (not 401).
To run it from the command line without changing any data, set `readOnly=true`, which skips every write except
sign-in and sign-out:

```bash
npx newman run docs/api/postman/TeamPulse.postman_collection.json \
  -e docs/api/postman/TeamPulse-local.postman_environment.json --env-var readOnly=true
```

## 5. Regenerating the docs

The specs, the collection and [endpoints.md](endpoints.md) are generated from the running services, so they always
match the code:

```bash
./deployment/local/start.sh
python3 deployment/local/scripts/api_docs.py            # Windows with Docker in WSL: --docker "wsl -d Ubuntu -e docker"
docker compose -f deployment/local/docker-compose.yml up -d --build gateway   # Swagger UI picks up the new specs
```
