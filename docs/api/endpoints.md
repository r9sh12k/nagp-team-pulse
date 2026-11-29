# API endpoint reference

Generated from the services' OpenAPI specs by `deployment/local/scripts/api_docs.py` — do not edit by hand. How to call the API: [README.md](README.md).

**68 endpoints** across 7 specs.

## web-bff (session) — 3 endpoints

Sign-in, session, sign-out. Spec: [openapi/web-bff.json](openapi/web-bff.json)

| Method | Path | Group | Summary |
|---|---|---|---|
| `GET` | `/bff/login` | Session | Start sign-in |
| `POST` | `/bff/logout` | Session | Sign out (also ends the identity session) |
| `GET` | `/bff/me` | Session | Who am I, plus the CSRF token for writes |

## Identity — 22 endpoints

Sign-in, organisation hierarchy, people, role grants, audit log. Spec: [openapi/identity.json](openapi/identity.json)

| Method | Path | Group | Summary |
|---|---|---|---|
| `GET` | `/api/v1/audit-events` | Access | Search the audit log |
| `POST` | `/api/v1/employee-imports` | Employee | Import employees from CSV |
| `GET` | `/api/v1/employee-imports/{jobId}` | Employee | Employee import status |
| `GET` | `/api/v1/employees` | Employee | List employees |
| `POST` | `/api/v1/employees` | Employee | Create employee |
| `GET` | `/api/v1/employees/{id}` | Employee | Get employee |
| `PATCH` | `/api/v1/employees/{id}` | Employee | Update employee |
| `POST` | `/api/v1/employees/{id}/offboard` | Employee | Offboard employee (leaver) |
| `PUT` | `/api/v1/employees/{id}/password` | Employee | Set or reset an employee's password (admin) |
| `PUT` | `/api/v1/employees/{id}/primary-membership` | Employee | Change an employee's home team |
| `GET` | `/api/v1/me` | Me | My profile and grants |
| `POST` | `/api/v1/me/password` | Me | Change my password |
| `POST` | `/api/v1/org/nodes` | Org | Create org node |
| `GET` | `/api/v1/org/nodes/{id}` | Org | Get org node |
| `PATCH` | `/api/v1/org/nodes/{id}` | Org | Update org node |
| `POST` | `/api/v1/org/nodes/{id}/archive` | Org | Archive org node |
| `POST` | `/api/v1/org/nodes/{id}/move` | Org | Move org node |
| `GET` | `/api/v1/org/tree` | Org | Organisation tree |
| `GET` | `/api/v1/role-assignments` | Access | List role assignments |
| `POST` | `/api/v1/role-assignments` | Access | Grant a role at a node |
| `DELETE` | `/api/v1/role-assignments/{id}` | Access | Revoke a role |
| `GET` | `/api/v1/roles` | Access | List roles and their permissions |

## Habit — 13 endpoints

Activity catalog, private habits, team goals. Spec: [openapi/habit.json](openapi/habit.json)

| Method | Path | Group | Summary |
|---|---|---|---|
| `GET` | `/api/v1/activity-types` | Activity Type | List activity types |
| `PUT` | `/api/v1/activity-types/{code}` | Activity Type | Create or update activity type |
| `GET` | `/api/v1/habits` | Habit | List habits |
| `POST` | `/api/v1/habits` | Habit | Create habit |
| `GET` | `/api/v1/habits/{id}` | Habit | Get habit |
| `DELETE` | `/api/v1/habits/{id}` | Habit | Archive habit |
| `PATCH` | `/api/v1/habits/{id}` | Habit | Update habit |
| `GET` | `/api/v1/team-goals` | Team Goal | List team goals |
| `POST` | `/api/v1/team-goals` | Team Goal | Create team goal |
| `DELETE` | `/api/v1/team-goals/{id}` | Team Goal | Archive team goal |
| `PATCH` | `/api/v1/team-goals/{id}` | Team Goal | Update team goal |
| `POST` | `/api/v1/team-goals/{id}/participants/me` | Team Goal | Join team goal |
| `DELETE` | `/api/v1/team-goals/{id}/participants/me` | Team Goal | Leave team goal |

## Event Tracking — 5 endpoints

Logging activities, progress and streaks. Spec: [openapi/event-tracking.json](openapi/event-tracking.json)

| Method | Path | Group | Summary |
|---|---|---|---|
| `POST` | `/api/v1/activities` | Activity | Log an activity |
| `DELETE` | `/api/v1/activities/{id}` | Activity | Retract an activity (within 24 h) |
| `GET` | `/api/v1/me/activities` | Activity | My activity history |
| `GET` | `/api/v1/me/progress` | Progress | My progress |
| `GET` | `/api/v1/me/streaks` | Progress | My streaks |

## Challenge — 16 endpoints

Challenges, enrolment, leaderboards, badges. Spec: [openapi/challenge.json](openapi/challenge.json)

| Method | Path | Group | Summary |
|---|---|---|---|
| `GET` | `/api/v1/badge-definitions` | Badge Definition | List badge definitions |
| `POST` | `/api/v1/badge-definitions` | Badge Definition | Create badge definition |
| `POST` | `/api/v1/badge-definitions/publish` | Badge Definition | Publish badge rules |
| `PATCH` | `/api/v1/badge-definitions/{code}` | Badge Definition | Update badge definition |
| `GET` | `/api/v1/challenges` | Challenge | List challenges |
| `POST` | `/api/v1/challenges` | Challenge | Create challenge |
| `GET` | `/api/v1/challenges/{id}` | Challenge | Get challenge |
| `PATCH` | `/api/v1/challenges/{id}` | Challenge | Update challenge |
| `POST` | `/api/v1/challenges/{id}/cancel` | Challenge | Cancel challenge |
| `POST` | `/api/v1/challenges/{id}/enrollments` | Participation | Join challenge |
| `DELETE` | `/api/v1/challenges/{id}/enrollments/me` | Participation | Leave challenge |
| `PATCH` | `/api/v1/challenges/{id}/enrollments/me` | Participation | Update my enrolment (alias, leaderboard opt-in) |
| `GET` | `/api/v1/challenges/{id}/leaderboard` | Participation | Challenge leaderboard |
| `GET` | `/api/v1/challenges/{id}/progress/me` | Participation | My progress in a challenge |
| `POST` | `/api/v1/challenges/{id}/publish` | Challenge | Publish challenge |
| `GET` | `/api/v1/me/badges` | Participation | My badges |

## Insight — 4 endpoints

k-anonymous team analytics and personal trends. Spec: [openapi/insight.json](openapi/insight.json)

| Method | Path | Group | Summary |
|---|---|---|---|
| `GET` | `/api/v1/insights/nodes/{id}/children` | Insight | Team analytics per child node (k-anonymous) |
| `GET` | `/api/v1/insights/nodes/{id}/trends` | Insight | Team trends for a node (k-anonymous) |
| `GET` | `/api/v1/insights/team-goals/{id}/progress` | Insight | Team goal progress (k-anonymous) |
| `GET` | `/api/v1/me/insights/trends` | Insight | My personal trends |

## Notification — 5 endpoints

Inbox and notification preferences. Spec: [openapi/notification.json](openapi/notification.json)

| Method | Path | Group | Summary |
|---|---|---|---|
| `GET` | `/api/v1/me/notification-preferences` | Inbox | My notification preferences |
| `PUT` | `/api/v1/me/notification-preferences` | Inbox | Update my notification preferences |
| `GET` | `/api/v1/me/notifications` | Inbox | My notifications (inbox) |
| `POST` | `/api/v1/me/notifications/read-all` | Inbox | Mark all notifications read |
| `POST` | `/api/v1/me/notifications/{id}/read` | Inbox | Mark a notification read |

