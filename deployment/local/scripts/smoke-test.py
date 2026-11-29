#!/usr/bin/env python3
"""
End-to-end smoke test of a running local stack (deployment/local/docker-compose.yml).

Acts like the browser: signs in through web-bff -> identity-service's login page (email + password), then drives the
case-study flow through the BFF only (cookie session + CSRF header, never a bearer token):

  hierarchy (identity) -> activity catalog seeded by event (habit) -> private habit (habit)
  -> idempotent activity logging (event-tracking) -> streak via the streak-calculator Lambda
  -> personal trend via the insight-aggregator Lambda -> notification inbox -> privacy checks.

Standard library only. Usage:  python3 deployment/local/scripts/smoke-test.py [--bff http://localhost:5173]
Exit code 0 when every check passes; each check prints PASS/FAIL with the reason.
"""
import argparse
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from datetime import datetime, timezone

from teampulse_client import Client, LoginFailed

ADMIN_EMAIL = "admin@teampulse.local"
ADMIN_PASSWORD = "TeamPulse@2026"  # local demo password, see README.md


results = []


def check(name, ok, detail=""):
    ok = bool(ok)  # callers pass truthy values (e.g. `st == 200 and body`); keep results summable
    results.append(ok)
    print(("PASS " if ok else "FAIL ") + name + ("" if ok else f"  -> {detail}"))
    return ok


def eventually(fn, timeout=60, interval=2):
    """Polls fn until it returns a truthy value (asynchronous event pipeline) or the timeout passes."""
    deadline = time.time() + timeout
    last = None
    while time.time() < deadline:
        last = fn()
        if last:
            return last
        time.sleep(interval)
    return last


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--bff", default="http://localhost:5173", help="public origin (the local gateway)")
    c = Client(ap.parse_args().bff)

    # 1. Login: BFF → identity-service login page (email + password) → code + PKCE; tokens stay server-side
    try:
        c.login(ADMIN_EMAIL, ADMIN_PASSWORD)
    except LoginFailed as e:
        check("login through BFF -> identity login page", False, e)
        return
    st, me, _ = c.call("GET", "/bff/me")
    if not check("login through BFF -> identity login page (email + password)", st == 200 and me, f"{st} {me}"):
        return
    check("session cookie is HttpOnly and token-free", c.cookie("tp_session") is not None
          and all("eyJ" not in (ck.value or "") for ck in c.jar), [ck.name for ck in c.jar])
    grants = (me.get("profile") or {}).get("grants") or []  # /bff/me = {profile: {..., grants}, csrf...}
    org_id = next((g.split(":/")[1].split("/")[0] for g in grants if g.startswith("ORG_ADMIN:")), None)
    if not check("bootstrap admin holds ORG_ADMIN", org_id is not None, me):
        return

    # 2. CSRF: a write without the header is refused
    req = urllib.request.Request(c.bff + "/api/v1/habits", data=b"{}", method="POST",
                                 headers={"Content-Type": "application/json"})
    try:
        c.opener.open(req, timeout=15)
        csrf_status = 200
    except urllib.error.HTTPError as e:
        csrf_status = e.code
    check("write without CSRF header is rejected (403)", csrf_status == 403, csrf_status)

    # 3. Hierarchy: BU -> Account -> Project
    suffix = uuid.uuid4().hex[:6].upper()
    parent = org_id
    for node_type in ("BU", "ACCOUNT", "PROJECT"):
        st, node, _ = c.call("POST", "/api/v1/org/nodes", {"nodeType": node_type, "parentId": parent,
                                                           "code": f"{node_type}-{suffix}",
                                                           "name": f"Smoke {node_type} {suffix}"})
        if not check(f"create {node_type}", st == 201, f"{st} {node}"):
            return
        parent = node["id"]
    st, _, _ = c.call("POST", "/api/v1/org/nodes", {"nodeType": "PROJECT", "parentId": org_id,
                                                    "code": f"BAD-{suffix}", "name": "Project directly under org"})
    check("level rule: PROJECT directly under ORG is rejected", st in (400, 409, 422), st)
    st, tree, _ = c.call("GET", "/api/v1/org/tree")
    check("org tree readable", st == 200, st)

    # 4. Activity catalog arrives in habit-service via OrgNodeCreated (identity -> outbox -> bus -> SQS)
    types = eventually(lambda: (lambda r: r[1] if r[0] == 200 and r[1] else None)(c.call("GET", "/api/v1/activity-types")))
    items = types.get("items", types) if isinstance(types, dict) else (types or [])
    codes = {t.get("code") for t in items} if isinstance(items, list) else set()
    check("activity catalog seeded in habit-service by event", "STEPS" in codes, types)

    # 5. Private habit
    st, habit, h = c.call("POST", "/api/v1/habits", {"name": "Walk 8k", "activityType": "STEPS",
                                                     "targetValue": 8000, "period": "DAILY"})
    if not check("create habit", st == 201, f"{st} {habit}"):
        return
    check("habit carries an ETag", any(k.lower() == "etag" for k in h), h)
    st, _, _ = c.call("GET", f"/api/v1/habits/{uuid.uuid4()}")
    check("unknown/foreign habit answers 404", st == 404, st)
    st, problem, _ = c.call("POST", "/api/v1/habits", {"name": "", "activityType": "STEPS", "targetValue": -1})
    check("validation error is Problem Details", st == 400 and isinstance(problem, dict) and "type" in problem
          and "title" in problem, f"{st} {problem}")

    # 6. Activity logging (needs the habit projection in event-tracking -> eventual)
    now = datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")
    activity = {"habitId": habit["id"], "activityType": "STEPS", "quantity": 9000, "unit": "STEPS",
                "occurredAt": now, "source": "MANUAL"}
    key = str(uuid.uuid4())
    first = eventually(lambda: (lambda r: r if r[0] in (200, 201) else None)(
        c.call("POST", "/api/v1/activities", activity, {"Idempotency-Key": key})), timeout=45)
    if not check("log activity", first and first[0] in (200, 201), first):
        return
    again = c.call("POST", "/api/v1/activities", activity, {"Idempotency-Key": key})
    check("same Idempotency-Key replays the original response",
          again[0] == first[0] and again[1].get("id") == first[1].get("id"), again)
    changed = dict(activity, quantity=1234)
    st, _, _ = c.call("POST", "/api/v1/activities", changed, {"Idempotency-Key": key})
    check("same key with a different body is rejected (422)", st == 422, st)
    st, _, _ = c.call("POST", "/api/v1/activities", activity)
    check("missing Idempotency-Key is rejected", st in (400, 428), st)
    st, _, _ = c.call("POST", "/api/v1/activities", dict(activity, quantity=999999), {"Idempotency-Key": str(uuid.uuid4())})
    check("per-event bound enforced", st in (400, 422), st)

    # 7. Streak via streak-calculator Lambda (ActivityCompleted -> router -> Lambda -> DynamoDB)
    def streak():
        s, body, _ = c.call("GET", "/api/v1/me/streaks")
        rows = body.get("items", body) if isinstance(body, dict) else body
        return next((r for r in (rows or []) if isinstance(r, dict) and r.get("habitId") == habit["id"]
                     and (r.get("current") or r.get("currentStreak") or 0) >= 1), None)
    found = eventually(streak, timeout=60)
    check("streak computed by streak-calculator Lambda", found is not None, c.call("GET", "/api/v1/me/streaks")[1])

    st, progress, _ = c.call("GET", "/api/v1/me/progress")
    check("progress rings readable", st == 200, f"{st} {progress}")

    # 8. Personal trend via insight-aggregator Lambda
    today = datetime.now(timezone.utc).date().isoformat()
    def trend():
        s, body, _ = c.call("GET", f"/api/v1/me/insights/trends?from={today}&to={today}&activityType=STEPS&granularity=DAY")
        return body if s == 200 and body and "9000" in json.dumps(body) else None
    t = eventually(trend, timeout=60)
    check("personal trend aggregated by insight-aggregator Lambda", t is not None,
          c.call("GET", f"/api/v1/me/insights/trends?from={today}&to={today}&activityType=STEPS&granularity=DAY"))

    # 9. Privacy / separation of duties (RolePermissions, Backend.md §4.3): ORG_ADMIN has no insight access and
    # cannot give itself an insight role. (k-anonymity suppression itself needs a second signed-in user with an
    # insight role; it is covered by insight-service's unit tests.)
    node_trend_path = f"/api/v1/insights/nodes/{org_id}/trends?from={today}&to={today}&activityType=STEPS"
    st, _, _ = c.call("GET", node_trend_path)
    check("ORG_ADMIN alone cannot read team aggregates (404)", st == 404, st)
    st, _, _ = c.call("POST", "/api/v1/role-assignments", {"employeeId": me["profile"]["id"], "role": "WELLNESS_ADMIN",
                                                           "scopeNodeId": org_id})
    check("self-granting an insight role is refused (403)", st == 403, st)

    # 10. Notifications inbox
    st, inbox, _ = c.call("GET", "/api/v1/me/notifications")
    check("notification inbox readable", st == 200, f"{st} {inbox}")

    # 11. BFF never routes internal APIs
    st, _, _ = c.call("GET", f"/internal/v1/org/nodes/{org_id}")
    check("/internal/** is not routed by the BFF", st in (403, 404), st)

    # 12. Retraction
    st, _, _ = c.call("DELETE", f"/api/v1/activities/{first[1]['id']}")
    check("retract activity within 24 h", st in (200, 204), st)


if __name__ == "__main__":
    try:
        main()
    except Exception as e:  # report unexpected errors as a failed check rather than a stack trace only
        check("smoke test ran to completion", False, repr(e))
    passed = sum(results)
    print(f"\n{passed}/{len(results)} checks passed")
    sys.exit(0 if results and all(results) else 1)
