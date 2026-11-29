# web

The TeamPulse web app: a SvelteKit 3 / Svelte 5 (runes) single-page app. It is hosted as static files
on S3 + CloudFront and talks only to `web-bff`. The browser never holds a token. It keeps an HttpOnly
session cookie and echoes the CSRF cookie on writes (ADR-005).

## Run locally

```bash
# the whole system (from the repository root) — or only the backends, see docs/local-deployment.md
./deployment/local/start.sh

npm install
npm run dev            # http://localhost:5173 — /bff and /api are proxied to the BFF on :8088
```

Opening the app sends you to identity-service's login page. Sign in with a work email and password; the demo
users are listed in the root `README.md` and seeded by `deployment/local/scripts/seed-demo.py`. You come back to
the page you asked for. The SPA never handles passwords or tokens: the BFF runs authorization code + PKCE and
keeps the tokens server-side. To point the dev server at another BFF, set `TP_BFF_URL`.

| Script | What it does |
|---|---|
| `npm run check` | svelte-check (types and a11y) |
| `npm test` | Vitest unit tests (grants/scope rules, formatting, axis scales) |
| `npm run build` | Static build in `build/` (fallback `index.html`) and the CSP step below |
| `npm run build:elements` | The shared widgets as custom elements, in `dist/elements/` |
| `npm run verify` | check + test + build |

## Routes (file-based, role-based navigation)

| Route | For | Backed by |
|---|---|---|
| `/` Today | everyone | progress, streaks, challenges, team goals, badges |
| `/habits`, `/habits/[id]` | everyone (own data only) | habit + event-tracking + insight |
| `/activity` | everyone | event-tracking history, undo within 24 h |
| `/challenges`, `/challenges/new`, `/challenges/[id]` | everyone; create/publish/cancel with `CHALLENGE_MANAGE` | challenge |
| `/team` | everyone; create/archive with `TEAM_GOAL_MANAGE` | habit + insight (k-anonymous) |
| `/analytics` | personal for everyone; team tab with `INSIGHT_VIEW_AGGREGATES` | insight |
| `/notifications`, `/profile` | everyone | notification, challenge badges |
| `/admin/organization`, `/people`, `/access` | `ORG_MANAGE` | identity |
| `/admin/audit` | `AUDIT_VIEW` | identity |
| `/admin/catalog` | `CATALOG_MANAGE` | habit |
| `/admin/badges` | `BADGE_MANAGE` | challenge |

Navigation and page guards use `src/lib/auth/grants.ts`, a mirror of `RolePermissions` and
`Grant.covers` from tp-starter-security. It only decides what the UI offers. Every service still
enforces access, so a stale mirror can hide a button but can never grant access.

## Structure

```
src/lib/
  api/          client.ts (fetch, CSRF, Problem Details, Idempotency-Key, If-Match), endpoints.ts, types.ts
  auth/         session (GET /bff/me), grants (role → permission, scope coverage)
  stores/       runes-based singletons: catalog, org directory, inbox badge, toasts, theme, confirm
  utils/        resource() (reactive, abortable data loading), URL-synced filters, formatting, scales
  styles/       tokens.css (the single, centrally governed design tokens), global + control styles
  components/
    ui/         Button, Card, Dialog, Field, Menu, Segmented, Switch, Pill, Toaster, ...
    filters/    FilterBar, MultiFilter (activity type / status), DateRangeFilter, SearchInput
    widgets/    ProgressRing, ProgressCard, TrendChart, LeaderboardTable, BarList, StatTile
    shell/      Sidebar, Topbar, CommandPalette (Ctrl/⌘ K), SignIn
  elements/     custom-element wrappers of the widgets
```

Filters live in the URL, so a filtered view can be shared and survives the back button. Pages derive
them from `page.url`. `resource()` re-runs, and aborts the stale request, whenever a filter changes.

## Privacy in the UI

- Team numbers come only from insight/challenge read models. Groups below k = 5 come back as
  `suppressed` and are drawn as hatched periods or "Too few" rows, never as a number.
- Sensitive activity types are offered only in personal views. Team analytics, challenges and team
  goals leave them out.
- The people leaderboard is opt-in, under an alias.
- The UI never asks for another person's wellness data.

## Reusable web components

`npm run build:elements` produces `teampulse-elements.js` and `tokens.css`. Together they register
`<tp-progress-ring>`, `<tp-progress-card>`, `<tp-trend-chart>` and `<tp-leaderboard-table>`. Other
internal apps can use them without Svelte. There is one implementation: the app uses the same
components directly.

```html
<link rel="stylesheet" href="tokens.css" />
<script type="module" src="teampulse-elements.js"></script>
<tp-progress-ring value="72" size="96" label="Steps today"></tp-progress-ring>
<tp-trend-chart unit="STEPS" label="Steps" points='[{"key":"2026-11-27","value":8100},{"key":"2026-11-28","value":null,"suppressed":true}]'></tp-trend-chart>
```

## Deployment notes

- `adapter-static` with `fallback: 'index.html'`. The CloudFront function in `deployment/aws/modules/edge`
  rewrites extension-less paths to `/index.html`.
- CloudFront sends `script-src 'self'`. SvelteKit's inline bootstrap script would be blocked, so
  `scripts/externalize-boot.mjs` moves it into a hashed file under `_app/immutable/`.
- Fonts are self-hosted (`@fontsource-variable/*`), which satisfies `default-src 'self'`.
- Cache `_app/immutable/*` forever. Serve `index.html` with `no-cache`.
