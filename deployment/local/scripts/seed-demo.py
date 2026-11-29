#!/usr/bin/env python3
"""
Seeds a clean demo organisation into a running local stack, through the public API only (as the org admin),
so every service receives the same events a real setup would produce:

  Acme Group
   └── Digital Engineering (BU)
        └── Contoso (Account)
             ├── Phoenix (Project)  7 people: a team lead + 6 employees  (team numbers visible, k = 5)
             └── Orion (Project)    2 people                            (team numbers hidden: fewer than 5)

Plus a wellness admin and a manager, demo passwords for everyone, and — unless --no-activity — habits, a
live challenge, a team goal and a week of logged steps so dashboards, leaderboards and analytics show data.
Idempotent: existing nodes, people and grants are reused. Users and passwords: README.md.

Usage:  python3 deployment/local/scripts/seed-demo.py [--bff http://localhost:5173] [--wait] [--no-activity] [--reset-passwords]
(docker compose runs it once, as the `seed` service, after every service is healthy.)
"""
import argparse
import random
import sys
import time
import uuid
from datetime import datetime, timedelta, timezone

from teampulse_client import Client, LoginFailed

PASSWORD = "TeamPulse@2026"  # local demo only
ADMIN = "admin@teampulse.local"
TZ = "Asia/Kolkata"

NODES = [  # (key, type, parent key, code, name)
    ("bu", "BU", "org", "DIGI", "Digital Engineering"),
    ("account", "ACCOUNT", "bu", "CONTOSO", "Contoso"),
    ("phoenix", "PROJECT", "account", "PHOENIX", "Phoenix"),
    ("orion", "PROJECT", "account", "ORION", "Orion"),
]
PEOPLE = [  # (number, name, email, home, role, scope)
    ("E-1001", "Priya Sharma", "priya.sharma@teampulse.local", "bu", "WELLNESS_ADMIN", "org"),
    ("E-1002", "Marcus Chen", "marcus.chen@teampulse.local", "bu", "MANAGER", "bu"),
    ("E-1003", "Aisha Khan", "aisha.khan@teampulse.local", "phoenix", "TEAM_LEAD", "phoenix"),
    ("E-1004", "Daniel Brooks", "daniel.brooks@teampulse.local", "phoenix", None, None),
    ("E-1005", "Emma Wilson", "emma.wilson@teampulse.local", "phoenix", None, None),
    ("E-1006", "Liam Patel", "liam.patel@teampulse.local", "phoenix", None, None),
    ("E-1007", "Sofia Garcia", "sofia.garcia@teampulse.local", "phoenix", None, None),
    ("E-1008", "Noah Kim", "noah.kim@teampulse.local", "phoenix", None, None),
    ("E-1009", "Olivia Martin", "olivia.martin@teampulse.local", "phoenix", None, None),
    ("E-1010", "Ethan Lee", "ethan.lee@teampulse.local", "orion", None, None),
    ("E-1011", "Mia Rossi", "mia.rossi@teampulse.local", "orion", None, None),
]


def ok(status, body, what):
    if status >= 300:
        sys.exit(f"FAILED {what}: {status} {body}")
    return body


def find_node(tree, parent_id, code):
    def walk(n, parent):
        if parent == parent_id and n.get("code") == code and n.get("status") != "ARCHIVED":
            return n
        for c in n.get("children") or []:
            hit = walk(c, n["id"])
            if hit:
                return hit
        return None
    return walk(tree, None)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--bff", default="http://localhost:5173", help="public origin (the local gateway)")
    ap.add_argument("--wait", action="store_true", help="wait for a freshly started stack (first boot, events in flight)")
    ap.add_argument("--no-activity", action="store_true")
    ap.add_argument("--reset-passwords", action="store_true", help="set the demo password even for existing people")
    args = ap.parse_args()

    admin = Client(args.bff)
    deadline = time.time() + (300 if args.wait else 0)
    while True:
        try:
            admin.login(ADMIN, PASSWORD)
            break
        except (LoginFailed, OSError) as e:
            if time.time() > deadline:
                sys.exit(f"Cannot sign in as {ADMIN}: {e}. Is the stack up (identity-service sets this password on start)?")
            time.sleep(5)
    print(f"signed in as {ADMIN}")
    if args.wait:  # the activity catalog is seeded by an event from the bootstrapped organisation
        eventually(lambda: any(t.get("code") == "STEPS" for t in (admin.call("GET", "/api/v1/activity-types")[1] or [])),
                   "activity catalog")

    # Hierarchy
    _, tree, _ = admin.call("GET", "/api/v1/org/tree")
    ids = {"org": tree["id"]}
    for key, node_type, parent, code, name in NODES:
        existing = find_node(tree, ids[parent], code)
        if existing:
            ids[key] = existing["id"]
            continue
        st, node, _ = admin.call("POST", "/api/v1/org/nodes", {"nodeType": node_type, "parentId": ids[parent],
                                                               "code": code, "name": name})
        ids[key] = ok(st, node, f"create {name}")["id"]
        print(f"created {node_type} {name}")
        _, tree, _ = admin.call("GET", "/api/v1/org/tree")

    # People, passwords, roles
    _, assignments, _ = admin.call("GET", "/api/v1/role-assignments?limit=100")
    granted = {(a["employeeId"], a["role"], a["scopeNodeId"]) for a in (assignments or {}).get("items", [])}
    people = {}
    for number, name, email, home, role, scope in PEOPLE:
        _, found, _ = admin.call("GET", "/api/v1/employees?q=" + urllib_quote(email))
        match = next((e for e in (found or {}).get("items", []) if e["email"] == email), None)
        created = match is None
        if created:
            st, match, _ = admin.call("POST", "/api/v1/employees", {"employeeNo": number, "email": email,
                                                                   "displayName": name, "timezone": TZ,
                                                                   "homeNodeId": ids[home]})
            ok(st, match, f"create {name}")
            print(f"created {name} <{email}>")
        people[email] = match["id"]
        if created or args.reset_passwords:
            ok(*admin.call("PUT", f"/api/v1/employees/{match['id']}/password", {"password": PASSWORD})[:2],
               f"password for {name}")
        if role and (match["id"], role, ids[scope]) not in granted:
            ok(*admin.call("POST", "/api/v1/role-assignments", {"employeeId": match["id"], "role": role,
                                                                 "scopeNodeId": ids[scope]})[:2], f"grant {role}")
            print(f"granted {role} to {name}")

    if not args.no_activity:
        seed_activity(args.bff, ids)
    print("\nDemo ready. Sign in at http://localhost:5173 — users and password: README.md")


def seed_activity(bff, ids):
    time.sleep(5)  # let role grants and new nodes propagate (events → projections)
    today = datetime.now(timezone(timedelta(hours=5, minutes=30))).date()

    lead = signed_in(bff, "aisha.khan@teampulse.local")
    _, goals, _ = lead.call("GET", "/api/v1/team-goals?limit=100")
    goal = next((g for g in (goals or {}).get("items", []) if g["name"] == "Phoenix 250k steps"), None)
    if not goal:
        goal = create_eventually(lead, "/api/v1/team-goals", {"nodeId": ids["phoenix"], "name": "Phoenix 250k steps",
                                                             "activityType": "STEPS", "targetValue": 250000,
                                                             "period": "WEEKLY", "startDate": str(today)}, "team goal")
        print("created team goal Phoenix 250k steps")

    manager = signed_in(bff, "marcus.chen@teampulse.local")
    _, existing, _ = manager.call("GET", "/api/v1/challenges?view=managed&limit=100")
    challenge = next((c for c in (existing or {}).get("items", []) if c["name"] == "December Step-Up"), None)
    if not challenge:
        challenge = create_eventually(manager, "/api/v1/challenges", {
            "scopeNodeId": ids["bu"], "name": "December Step-Up",
            "description": "Most steps per person over three weeks. Teams under 5 people take part without a score.",
            "teamLevel": "PROJECT", "activityTypes": ["STEPS"], "metric": "SUM_QUANTITY", "goalValue": 150000,
            "startDate": str(today), "endDate": str(today + timedelta(days=21))}, "challenge")
        ok(*manager.call("POST", f"/api/v1/challenges/{challenge['id']}/publish")[:2], "publish challenge")
        print("created and published challenge December Step-Up")
    time.sleep(2)

    random.seed(7)
    for number, name, email, home, role, scope in PEOPLE:
        if home not in ("phoenix", "orion"):
            continue
        c = signed_in(bff, email)
        _, habits, _ = c.call("GET", "/api/v1/habits?limit=20")
        if (habits or {}).get("items"):
            continue  # already seeded
        _, habit, _ = c.call("POST", "/api/v1/habits", {"name": "Daily walk", "activityType": "STEPS",
                                                         "targetValue": 8000, "period": "DAILY",
                                                         "reminderTime": "18:30"})
        alias = name.split()[0] + " " + random.choice(["the Swift", "on the Move", "Strides", "Steps", "Sprint"])
        c.call("POST", f"/api/v1/challenges/{challenge['id']}/enrollments",
               {"alias": alias, "leaderboardOptIn": random.random() < 0.6}, {"Idempotency-Key": str(uuid.uuid4())})
        if home == "phoenix":
            c.call("POST", f"/api/v1/team-goals/{goal['id']}/participants/me")
        time.sleep(1.5)  # enrollment reaches the challenge-progress Lambda before the first activity
        for back in range(6, -1, -1):  # a week of walks, the last one today
            when = datetime.now(timezone.utc) - timedelta(days=back, hours=1)
            steps = random.randint(5200, 11800)
            body = {"activityType": "STEPS", "quantity": steps, "unit": "STEPS",
                    "occurredAt": when.replace(microsecond=0).isoformat().replace("+00:00", "Z"), "source": "MANUAL"}
            if home == "phoenix" and back % 2 == 0:
                body["teamGoalId"] = goal["id"]
            else:
                body["habitId"] = habit["id"]
            c.call("POST", "/api/v1/activities", body, {"Idempotency-Key": str(uuid.uuid4())})
        print(f"seeded a week of steps for {name}")


def eventually(check, what, timeout=180):
    """Waits for an asynchronous projection (events → other services) to catch up."""
    end = time.time() + timeout
    while time.time() < end:
        if check():
            return
        time.sleep(3)
    sys.exit(f"Timed out waiting for {what}")


def create_eventually(client, path, body, what, timeout=180):
    """POSTs until the receiving service knows the referenced node (its node directory is event-fed)."""
    end = time.time() + timeout
    while True:
        st, res, _ = client.call("POST", path, body)
        if st < 300 or time.time() > end or st not in (400, 403, 404, 409, 422, 503):
            return ok(st, res, what)
        time.sleep(3)


def signed_in(bff, email):
    c = Client(bff)
    try:
        c.login(email, PASSWORD)
    except LoginFailed as e:
        sys.exit(f"Cannot sign in as {email}: {e}")
    return c


def urllib_quote(s):
    from urllib.parse import quote
    return quote(s)


if __name__ == "__main__":
    main()
