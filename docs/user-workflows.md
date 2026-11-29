# TeamPulse — user workflows

How each kind of user works with TeamPulse, and what happens in the system behind each step. The diagrams are Mermaid,
so GitHub renders them. Event names match `deployment/aws/events/routing.yaml`. To try any workflow, sign in locally
as the demo user in brackets; every demo user's password is `TeamPulse@2026` (see the root README).

## Roles at a glance

Roles are granted at a node of the organisation tree (Org → Business Unit → Account → Project) and cover everything
below it. Navigation shows only what a person's roles allow.

```mermaid
flowchart LR
  E[Employee<br/><i>everyone</i>] --> E1[Today · Habits · Activity<br/>Challenges · Team goals · Analytics: own trends]
  TL[Team lead<br/><i>Aisha</i>] --> T1[Team goals for the team<br/>team analytics: k ≥ 5]
  M[Manager<br/><i>Marcus</i>] --> M1[Challenges they run<br/>team goals · team analytics]
  WA[Wellness admin<br/><i>Priya</i>] --> W1[Activity catalog · Badge rules<br/>analytics for the whole scope]
  OA[Org admin<br/><i>admin@</i>] --> O1[Organization · People · Access<br/>Audit log · passwords]
```

Separation of duties: an org admin manages structure and people but sees **no** wellness analytics, and nobody can
grant themselves a role.

---

## W1. Sign in

```mermaid
sequenceDiagram
  actor U as Employee
  participant App as SPA (browser)
  participant BFF as web-bff
  participant ID as identity-service
  U->>App: open TeamPulse
  App->>BFF: GET /bff/me → 401
  App->>BFF: GET /bff/login
  BFF-->>U: login page (/auth/login)
  U->>ID: email + password
  alt wrong password (5th time: locked 15 min)
    ID-->>U: "That email and password don't match"
  else correct
    ID-->>BFF: authorization code (PKCE)
    BFF->>ID: exchange code → tokens (kept server-side)
    BFF-->>App: session cookie
    App->>BFF: GET /bff/me → profile + grants → role-based navigation
  end
```

Passwords: an org admin sets or resets them in **Admin → People → Password**, which also unlocks the account.
Everyone can change their own in **Profile → Password**.

## W2. Org admin sets up the organisation (admin@teampulse.local)

```mermaid
flowchart TD
  A[Admin → Organization:<br/>create Business Unit → Account → Project nodes] --> B[Admin → People:<br/>add a person, or import a CSV]
  B --> C[Set each person's home team<br/>and initial password]
  C --> D[Admin → Access:<br/>grant WELLNESS_ADMIN / MANAGER / TEAM_LEAD at a node]
  D --> E[Admin → Audit log:<br/>every change is recorded]
  A -. OrgNode* events .-> X((habit, challenge,<br/>insight-aggregator))
  B -. EmployeeOnboarded .-> N((notification))
```

## W3. Wellness admin defines what counts (priya.sharma@teampulse.local)

```mermaid
flowchart LR
  P1[Activity catalog:<br/>create or update activity types<br/>e.g. STEPS, MEDITATION] -- ActivityTypeChanged --> P2((event-tracking,<br/>challenge))
  P3[Badges: edit badge rules<br/>streak length, totals, challenge results] --> P4[Publish rules] -- BadgeRulesPublished --> P5((badge-evaluator λ))
```

## W4. Manager runs a challenge (marcus.chen@teampulse.local)

```mermaid
stateDiagram-v2
  [*] --> DRAFT: create (name, activity type, target, dates, eligible teams)
  DRAFT --> DRAFT: edit
  DRAFT --> PUBLISHED: publish → ChallengePublished (employees notified)
  PUBLISHED --> ACTIVE: start date reached
  ACTIVE --> COMPLETED: end date → hourly close-out tick → ChallengeCompleted → final badges
  DRAFT --> CANCELLED: cancel
  PUBLISHED --> CANCELLED: cancel
  ACTIVE --> CANCELLED: cancel
  COMPLETED --> [*]
  CANCELLED --> [*]
```

Employees in the eligible teams see published challenges and join them. They can opt in to the people leaderboard
under an alias; the team leaderboard ranks teams on per-person scores.

## W5. Employee daily loop: log activity → streaks, progress, badges, insights (daniel.brooks@teampulse.local)

This is the case study's end-to-end flow (steps 1–9):

```mermaid
sequenceDiagram
  actor U as Employee
  participant App as SPA
  participant T as event-tracking-service
  participant EB as EventBridge → SQS
  participant SC as λ streak-calculator
  participant CP as λ challenge-progress
  participant BE as λ badge-evaluator
  participant IA as λ insight-aggregator
  participant N as notification-service
  U->>App: Log activity (e.g. 6,000 steps)
  App->>T: POST /api/v1/activities (Idempotency-Key)
  T->>T: save activity + outbox row (one transaction, RDS)
  T-->>App: 201 (UI updates optimistically)
  T->>EB: ActivityCompleted (outbox relay)
  par fan-out, one queue per consumer
    EB->>SC: update streak (DynamoDB tp-streaks)
    SC->>EB: StreakUpdated / StreakMilestoneReached
  and
    EB->>CP: update challenge progress + leaderboards (tp-challenge)
    CP->>EB: ChallengeProgressUpdated
  and
    EB->>IA: aggregate daily team + team-goal totals (tp-insights)
  end
  EB->>BE: evaluate badge rules
  BE->>EB: BadgeAwarded
  EB->>N: milestone / badge / progress notifications
  N-->>U: inbox + email (respecting quiet hours)
  U->>App: Today / Challenges / Analytics show the new streak, rank, badge and trend
```

A mistaken entry can be retracted within 24 hours (`ActivityRetracted`). Every consumer reverses its effect.

## W6. Team lead runs a team goal (aisha.khan@teampulse.local)

```mermaid
flowchart LR
  G1[Create team goal for the team<br/>e.g. Phoenix 250k steps this month] -- TeamGoalCreated --> G2((event-tracking,<br/>insight-aggregator))
  G3[Team members join] --> G4[Members log activity] -- ActivityCompleted --> G5((insight-aggregator λ:<br/>daily goal totals))
  G5 --> G6[insight-service: progress widget shows the team total<br/>only when ≥ 5 contributors]
```

## W7. Manager views team analytics with privacy

```mermaid
flowchart TD
  Q[Manager opens Analytics for a node] --> S{Node inside the manager's grant?}
  S -- no --> R404[404: the node's existence is not revealed]
  S -- yes --> K{At least 5 contributors in the cell?}
  K -- no --> SUP[Value suppressed: shown as 'fewer than 5'<br/>+ complementary suppression of siblings]
  K -- yes --> V[Aggregated trend shown<br/>never per-person data]
```

Example: Orion has 2 people, so its team numbers stay hidden from everyone (sign in as Marcus and compare Phoenix
with Orion).

## W8. Reminders and notifications

```mermaid
sequenceDiagram
  participant SCH as EventBridge Scheduler
  participant N as notification-service
  participant SES as SES (local: Mailpit)
  actor U as Employee
  SCH->>N: ReminderTick every 15 min
  N->>N: whose habit reminders are due in their timezone?
  alt inside the person's quiet hours (default 22:00–07:00)
    N->>N: defer until quiet hours end
  else
    N->>U: inbox notification
    N->>SES: email (unless the person opted out of that kind)
  end
  U->>N: Notifications → mark read · Profile → preferences
```

## W9. Offboarding a leaver

```mermaid
flowchart LR
  O1[Org admin: People → Offboard] --> O2[identity: status LEAVER,<br/>sign-in refused, roles revoked]
  O2 -- EmployeeOffboarded --> O3((every consumer: habit, tracking,<br/>challenge, notification, all 4 λ))
  O3 --> O4[personal data removed or anonymised<br/>per context]
  O4 -- ErasureCompleted --> O5[identity tracks completion;<br/>overdue erasure raises an alarm]
```
