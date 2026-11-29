# Multi-role end-to-end suite

Browser tests (Playwright, headless Chrome) of the whole system through the real UI. They use the SPA,
web-bff, every service, the Lambdas in the local event router, DynamoDB, Postgres and Mailpit. Each run
creates its own org branch and people under a random suffix, so runs don't collide.

| Phase | Who | What |
|---|---|---|
| `1-admin` | org admin | builds BU → account → 2 projects; adds 11 people; grants wellness admin, manager and team lead; checks rejections (duplicate code or email, self-grant) and the audit log |
| `2-roles` | wellness admin, manager, team lead | private activity type, badge rule and publish; challenge draft → edit → publish; scope-limited pickers; team goal |
| `3-members` | 8 employees | first login (email linking), habit, join the challenge (some opt in under an alias), join the team goal, log activity; privacy guards |
| `4-outcomes` | all | Lambda results: points, per-person team score, k-anonymity (Beacon has 2 people), complementary suppression, opt-in board, badge, team goal %, manager analytics |
| `5-more` | all | notifications and email, preferences, `If-Match` conflict (412), pause/resume, leave, cancel, sign-out, no self-revoke, revoke, offboard, leaver login refused |
| `6-edges` | employee, admin | service outage and recovery, session expiry, another person's habit (404), unknown route, mobile layout |

## Run

1. Start the local stack: `./deployment/local/start.sh` from the repository root. The suite talks to
   http://localhost:5173 (override with `TP_APP_URL`).
2. Run the suite. People sign in on identity-service's login page with email + password. Phase 1 creates
   everyone, and sets the first person's password through the People panel and the rest through the API.
   ```bash
   DOCKER="docker" CHROME_PATH="/path/to/chrome" node e2e/run-all.mjs
   ```
   On Windows with Docker in WSL, use `DOCKER="wsl -d Ubuntu -e docker"`.

Screenshots go to `e2e/shots/e2e/`.

## Edge-case probes

Run these after a full run; they reuse its people from `.state.json`. All personas use the demo password (`TP_DEMO_PASSWORD`, default `TeamPulse@2026`).

| Script | What it does |
|---|---|
| `probe-api.mjs` | About 125 boundary and invalid-input cases on every API through the BFF session. Flags any 5xx, any invalid input that gets accepted, and any valid input that gets refused. |
| `probe-ui.mjs` | Long, unbroken and HTML-like names; fuzzed URLs; the log dialog (no habits, empty or future time, double Enter, Undo on a backdated entry); alias conflicts; Edit only on drafts; past start dates; equal quiet hours. |
| `probe-overflow.mjs` | Maximum-length names on every page that shows them, at 1440 px and 390 px: no page may scroll sideways. |
| `probe-ratelimit.mjs` | Checks that the BFF write limit (60 per minute) is per user: one user's burst must not block another. |

**Emails during quiet hours:** people get default quiet hours of 22:00–07:00 in their timezone, so
emails created in that window are deferred. The Mailpit check in `5-more` therefore only passes outside
it.
