#!/usr/bin/env python3
"""Regenerates the API documentation in docs/api/ from the running local stack.

    python3 deployment/local/scripts/api_docs.py                 # Docker on this machine
    python3 deployment/local/scripts/api_docs.py --docker "wsl -d Ubuntu -e docker"   # Windows, Docker in WSL

Writes:
  docs/api/openapi/<service>.json                 OpenAPI 3.1 spec per service (as seen through the gateway)
  docs/api/postman/TeamPulse.postman_collection.json
  docs/api/postman/TeamPulse-local.postman_environment.json
  docs/api/endpoints.md                           endpoint reference generated from the specs

Each service serves its spec at /v3/api-docs inside the Docker network (springdoc, public /api/** only). The specs are
fetched with `docker exec`, so no service port has to be published. Standard library only.
"""
import argparse
import copy
import json
import pathlib
import re
import shlex
import subprocess
import uuid

ROOT = pathlib.Path(__file__).resolve().parents[3]
OUT = ROOT / "docs" / "api"

SERVICES = [  # (compose service, port, title, what it owns)
    ("identity", 8080, "Identity", "Sign-in, organisation hierarchy, people, role grants, audit log"),
    ("habit", 8082, "Habit", "Activity catalog, private habits, team goals"),
    ("event-tracking", 8083, "Event Tracking", "Logging activities, progress and streaks"),
    ("challenge", 8084, "Challenge", "Challenges, enrolment, leaderboards, badges"),
    ("insight", 8085, "Insight", "k-anonymous team analytics and personal trends"),
    ("notification", 8086, "Notification", "Inbox and notification preferences"),
]
NIL_UUID = "00000000-0000-0000-0000-000000000000"

SECURITY_SCHEMES = {
    "session": {
        "type": "apiKey", "in": "cookie", "name": "tp_session",
        "description": "Browser session issued by web-bff after sign-in (`__Host-tp_session` in AWS). "
                       "Sign in at /bff/login; the browser never holds an access token.",
    },
    "csrf": {
        "type": "apiKey", "in": "header", "name": "X-XSRF-TOKEN",
        "description": "Required on POST, PUT, PATCH and DELETE: the value of the XSRF-TOKEN cookie "
                       "(or `csrfToken` from GET /bff/me).",
    },
}
SERVERS = [
    {"url": "http://localhost:5173", "description": "Local stack (deployment/local, nginx gateway)"},
    {"url": "https://{domain}", "description": "AWS (CloudFront)",
     "variables": {"domain": {"default": "dev.teampulse.example.com"}}},
]


def fetch_spec(docker, service, port):
    cmd = shlex.split(docker) + ["exec", f"teampulse-local-{service}-1", "curl", "-sf",
                                 f"http://localhost:{port}/v3/api-docs"]
    return json.loads(subprocess.run(cmd, check=True, capture_output=True, text=True).stdout)


def tag_name(tag):
    """springdoc tags controllers as 'habit-controller'; make them readable ('Habit')."""
    words = [w for w in tag.split("-") if w != "controller"]
    return " ".join(w.capitalize() for w in words) or tag


GENERIC = {"list": "List", "get": "Get", "create": "Create", "update": "Update", "delete": "Delete",
           "remove": "Remove", "replace": "Replace", "patch": "Update"}


def singular(word):
    if word.endswith("ies"):
        return word[:-3] + "y"
    return word[:-1] if word.endswith("s") and not word.endswith("ss") else word


# Where the method name alone does not say what it acts on (method, path) -> summary
OVERRIDES = {
    ("get", "/api/v1/audit-events"): "Search the audit log",
    ("post", "/api/v1/employee-imports"): "Import employees from CSV",
    ("get", "/api/v1/employee-imports/{jobId}"): "Employee import status",
    ("post", "/api/v1/employees/{id}/offboard"): "Offboard employee (leaver)",
    ("put", "/api/v1/employees/{id}/password"): "Set or reset an employee's password (admin)",
    ("put", "/api/v1/employees/{id}/primary-membership"): "Change an employee's home team",
    ("get", "/api/v1/me"): "My profile and grants",
    ("post", "/api/v1/me/password"): "Change my password",
    ("post", "/api/v1/org/nodes/{id}/archive"): "Archive org node",
    ("post", "/api/v1/org/nodes/{id}/move"): "Move org node",
    ("get", "/api/v1/org/tree"): "Organisation tree",
    ("post", "/api/v1/role-assignments"): "Grant a role at a node",
    ("delete", "/api/v1/role-assignments/{id}"): "Revoke a role",
    ("get", "/api/v1/roles"): "List roles and their permissions",
    ("put", "/api/v1/activity-types/{code}"): "Create or update activity type",
    ("delete", "/api/v1/habits/{id}"): "Archive habit",
    ("delete", "/api/v1/team-goals/{id}"): "Archive team goal",
    ("post", "/api/v1/team-goals/{id}/participants/me"): "Join team goal",
    ("delete", "/api/v1/team-goals/{id}/participants/me"): "Leave team goal",
    ("post", "/api/v1/activities"): "Log an activity",
    ("delete", "/api/v1/activities/{id}"): "Retract an activity (within 24 h)",
    ("get", "/api/v1/me/activities"): "My activity history",
    ("get", "/api/v1/me/progress"): "My progress",
    ("get", "/api/v1/me/streaks"): "My streaks",
    ("post", "/api/v1/badge-definitions/publish"): "Publish badge rules",
    ("post", "/api/v1/challenges/{id}/cancel"): "Cancel challenge",
    ("post", "/api/v1/challenges/{id}/enrollments"): "Join challenge",
    ("delete", "/api/v1/challenges/{id}/enrollments/me"): "Leave challenge",
    ("patch", "/api/v1/challenges/{id}/enrollments/me"): "Update my enrolment (alias, leaderboard opt-in)",
    ("get", "/api/v1/challenges/{id}/leaderboard"): "Challenge leaderboard",
    ("get", "/api/v1/challenges/{id}/progress/me"): "My progress in a challenge",
    ("post", "/api/v1/challenges/{id}/publish"): "Publish challenge",
    ("get", "/api/v1/me/badges"): "My badges",
    ("get", "/api/v1/insights/nodes/{id}/children"): "Team analytics per child node (k-anonymous)",
    ("get", "/api/v1/insights/nodes/{id}/trends"): "Team trends for a node (k-anonymous)",
    ("get", "/api/v1/insights/team-goals/{id}/progress"): "Team goal progress (k-anonymous)",
    ("get", "/api/v1/me/insights/trends"): "My personal trends",
    ("get", "/api/v1/me/notification-preferences"): "My notification preferences",
    ("put", "/api/v1/me/notification-preferences"): "Update my notification preferences",
    ("get", "/api/v1/me/notifications"): "My notifications (inbox)",
    ("post", "/api/v1/me/notifications/read-all"): "Mark all notifications read",
    ("post", "/api/v1/me/notifications/{id}/read"): "Mark a notification read",
}


def summary_for(path, method, op):
    """Readable summary from springdoc's operationId (e.g. list_1 on /api/v1/employees -> 'List employees')."""
    if (method, path) in OVERRIDES:
        return OVERRIDES[(method, path)]
    name = re.sub(r"_\d+$", "", op.get("operationId", method))
    if name == "create":  # POST to a collection creates one item
        statics = [s for s in path.removeprefix("/api/v1/").split("/") if s and not s.startswith("{")]
        words = [s.replace("-", " ") for s in statics]
        return "Create " + " ".join(words[:-1] + [singular(words[-1])]) if words else "Create"
    segments = [s for s in path.removeprefix("/api/v1/").split("/") if s]
    statics = [s for s in segments if not s.startswith("{")]
    resource = " ".join(statics).replace("-", " ").replace("me ", "my ", 1) if statics else "resource"
    ends_with_param = bool(segments) and segments[-1].startswith("{")
    if name in GENERIC:
        if ends_with_param:
            last = statics[-1].replace("-", " ") if statics else "resource"
            prefix = " ".join(statics[:-1]).replace("-", " ")
            return f"{GENERIC[name]} {(prefix + ' ') if prefix else ''}{singular(last)}".replace("me ", "my ", 1)
        return f"{GENERIC[name]} {resource}"
    words = re.sub(r"([a-z0-9])([A-Z])", r"\1 \2", name).lower().split()
    text = " ".join(words)
    return text[:1].upper() + text[1:]


def normalise(spec, title, owns):
    spec = copy.deepcopy(spec)
    spec["info"] = {
        "title": f"TeamPulse {title} API",
        "version": "v1",
        "description": f"{owns}.\n\nAll calls go through web-bff on the public origin: sign in first "
                       "(GET /bff/login), then send the session cookie, plus X-XSRF-TOKEN on writes. "
                       "Errors are RFC 9457 Problem Details.",
    }
    spec["servers"] = SERVERS
    comps = spec.setdefault("components", {})
    comps["securitySchemes"] = SECURITY_SCHEMES
    spec["security"] = [{"session": [], "csrf": []}]
    for path, path_item in spec.get("paths", {}).items():
        for method, op in path_item.items():
            if not isinstance(op, dict):
                continue
            if "tags" in op:
                op["tags"] = [tag_name(t) for t in op["tags"]]
            if method in ("get", "post", "put", "patch", "delete") and not op.get("summary"):
                op["summary"] = summary_for(path, method, op)
    return spec


def bff_spec():
    return {
        "openapi": "3.1.0",
        "info": {"title": "TeamPulse web-bff (session) API", "version": "v1",
                 "description": "Sign-in, session and sign-out. Every /api/v1/** path of the other specs is "
                                "relayed by web-bff to the owning service with the user's access token."},
        "servers": SERVERS,
        "components": {"securitySchemes": SECURITY_SCHEMES, "schemas": {
            "Me": {"type": "object", "properties": {
                "profile": {"type": "object", "properties": {
                    "id": {"type": "string", "format": "uuid"}, "displayName": {"type": "string"},
                    "email": {"type": "string"}, "homePath": {"type": "string"},
                    "grants": {"type": "array", "items": {"type": "string"}}}},
                "csrfHeaderName": {"type": "string", "example": "X-XSRF-TOKEN"},
                "csrfToken": {"type": "string"}}}}},
        "paths": {
            "/bff/login": {"get": {
                "tags": ["Session"], "operationId": "login", "security": [],
                "summary": "Start sign-in",
                "description": "Redirects to identity-service's email + password page (OAuth 2.1 authorization "
                               "code + PKCE). After sign-in the browser returns to the app with a session cookie.",
                "responses": {"302": {"description": "Redirect to /auth/login"}}}},
            "/bff/me": {"get": {
                "tags": ["Session"], "operationId": "me", "security": [{"session": []}],
                "summary": "Who am I, plus the CSRF token for writes",
                "responses": {"200": {"description": "Signed in", "content": {"application/json": {
                    "schema": {"$ref": "#/components/schemas/Me"}}}},
                    "401": {"description": "Not signed in"}}}},
            "/bff/logout": {"post": {
                "tags": ["Session"], "operationId": "logout", "security": [{"session": [], "csrf": []}],
                "summary": "Sign out (also ends the identity session)",
                "responses": {"302": {"description": "Redirect to the login page"}}}},
        },
    }


# ---------------------------------------------------------------- Postman
def example(schema, spec, depth=0):
    """A small, valid-looking JSON example for a schema."""
    if schema is None or depth > 4:
        return None
    if "$ref" in schema:
        name = schema["$ref"].rsplit("/", 1)[-1]
        return example(spec.get("components", {}).get("schemas", {}).get(name), spec, depth + 1)
    if "example" in schema:
        return schema["example"]
    if "enum" in schema:
        return schema["enum"][0]
    for key in ("oneOf", "anyOf", "allOf"):
        if key in schema and schema[key]:
            return example(schema[key][0], spec, depth + 1)
    t = schema.get("type")
    if isinstance(t, list):
        t = next((x for x in t if x != "null"), "string")
    fmt = schema.get("format")
    if t == "object" or "properties" in schema:
        props = schema.get("properties", {})
        required = schema.get("required", list(props))
        return {k: example(v, spec, depth + 1) for k, v in props.items() if k in required}
    if t == "array":
        item = example(schema.get("items"), spec, depth + 1)
        return [] if item is None else [item]
    if t == "integer":
        return schema.get("minimum", 1)
    if t == "number":
        return schema.get("minimum", 1.0)
    if t == "boolean":
        return True
    return {"uuid": NIL_UUID, "date": "2026-12-01", "date-time": "2026-12-01T09:00:00Z",
            "email": "someone@teampulse.local"}.get(fmt, "string")


def to_var(name):
    return re.sub(r"[^A-Za-z0-9]", "", name)


def postman_item(path, method, op, spec, variables):
    url_path = re.sub(r"\{([^}]+)\}", lambda m: "{{" + to_var(m.group(1)) + "}}", path)
    for p in re.findall(r"\{([^}]+)\}", path):
        variables.setdefault(to_var(p), NIL_UUID)
    query = []
    for prm in op.get("parameters", []):
        if prm.get("in") == "query":
            val = example(prm.get("schema"), spec)
            query.append({"key": prm["name"], "value": "" if val is None else str(val),
                          "disabled": not prm.get("required", False),
                          "description": prm.get("description", "")})
    request = {
        "method": method.upper(),
        "header": [],
        "url": {"raw": "{{baseUrl}}" + url_path + ("?" + "&".join(f"{q['key']}={q['value']}" for q in query if not q["disabled"]) if any(not q["disabled"] for q in query) else ""),
                "host": ["{{baseUrl}}"], "path": [s for s in url_path.split("/") if s], "query": query},
        "description": op.get("description") or op.get("summary") or "",
    }
    body = op.get("requestBody", {}).get("content", {})
    if "application/json" in body:
        request["header"].append({"key": "Content-Type", "value": "application/json"})
        request["body"] = {"mode": "raw", "raw": json.dumps(example(body["application/json"].get("schema"), spec),
                                                           indent=2), "options": {"raw": {"language": "json"}}}
    elif "multipart/form-data" in body:
        request["body"] = {"mode": "formdata", "formdata": [{"key": "file", "type": "file", "src": []}]}
    name = op.get("summary") or f"{method.upper()} {path}"
    return {"name": name, "request": request}


SIGN_IN = [
    {"name": "1. Start sign-in (follows redirects to the login page)",
     "event": [{"listen": "test", "script": {"type": "text/javascript", "exec": [
         "const m = pm.response.text().match(/name=\"_csrf\"\\s+value=\"([^\"]+)\"/);",
         "pm.test('login page shown', () => pm.expect(m, 'no _csrf field in the login page').to.not.be.null);",
         "if (m) pm.collectionVariables.set('loginCsrf', m[1]);"]}}],
     "request": {"method": "GET", "header": [], "url": {"raw": "{{baseUrl}}/bff/login", "host": ["{{baseUrl}}"],
                                                        "path": ["bff", "login"]}}},
    {"name": "2. Submit email + password",
     "event": [{"listen": "test", "script": {"type": "text/javascript", "exec": [
         "pm.test('signed in (back on the app, not the login page)', () => {",
         "  pm.expect(pm.response.code).to.equal(200);",
         "  pm.expect(pm.response.text()).to.not.include('name=\"password\"');",
         "});"]}}],
     "request": {"method": "POST", "header": [],
                 "body": {"mode": "urlencoded", "urlencoded": [
                     {"key": "email", "value": "{{email}}"}, {"key": "password", "value": "{{password}}"},
                     {"key": "_csrf", "value": "{{loginCsrf}}"}]},
                 "url": {"raw": "{{baseUrl}}/auth/login", "host": ["{{baseUrl}}"], "path": ["auth", "login"]}}},
    {"name": "3. Who am I (stores the CSRF token for writes)",
     "event": [{"listen": "test", "script": {"type": "text/javascript", "exec": [
         "pm.test('session works', () => pm.expect(pm.response.code).to.equal(200));",
         "const body = pm.response.json();",
         "pm.collectionVariables.set('xsrf', body.csrfToken);",
         "pm.collectionVariables.set('myEmployeeId', body.profile.id);"]}}],
     "request": {"method": "GET", "header": [], "url": {"raw": "{{baseUrl}}/bff/me", "host": ["{{baseUrl}}"],
                                                        "path": ["bff", "me"]}}},
]
SIGN_OUT = {"name": "Sign out", "request": {"method": "POST", "header": [],
                                            "url": {"raw": "{{baseUrl}}/bff/logout", "host": ["{{baseUrl}}"],
                                                    "path": ["bff", "logout"]}}}

COLLECTION_PRE_REQUEST = [
    "// Writes need the CSRF token: sign in first (folder 'Sign in'), which stores it in {{xsrf}}.",
    "if (!['GET', 'HEAD', 'OPTIONS'].includes(pm.request.method)) {",
    "  const token = pm.collectionVariables.get('xsrf') || pm.cookies.get('XSRF-TOKEN');",
    "  if (token) pm.request.headers.upsert({ key: 'X-XSRF-TOKEN', value: token });",
    "}",
    "// readOnly=true (e.g. newman --env-var readOnly=true) runs only reads, leaving the data untouched.",
    "if (String(pm.variables.get('readOnly')) === 'true' && pm.request.method !== 'GET'",
    "    && !pm.info.requestName.match(/^[0-9]\\. |^Sign out$/)) {",
    "  pm.execution.skipRequest();",
    "}",
]
COLLECTION_TEST = [
    "pm.test('no server error', () => pm.expect(pm.response.code).to.be.below(500));",
    "if (!pm.info.requestName.match(/^[0-9]\\. /)) {",
    "  pm.test('signed in (not 401)', () => pm.expect(pm.response.code).to.not.equal(401));",
    "}",
]


def postman(specs):
    variables = {"baseUrl": "http://localhost:5173", "email": "admin@teampulse.local", "password": "TeamPulse@2026",
                 "loginCsrf": "", "xsrf": "", "readOnly": "false", "myEmployeeId": NIL_UUID}
    folders = [{"name": "Sign in", "description": "Run these three first (or once per session).", "item": SIGN_IN}]
    for (service, _, title, owns), spec in specs:
        items = []
        for path, path_item in sorted(spec.get("paths", {}).items()):
            for method in ("get", "post", "put", "patch", "delete"):
                if method in path_item:
                    items.append(postman_item(path, method, path_item[method], spec, variables))
        folders.append({"name": f"{title} service", "description": owns, "item": items})
    folders.append({"name": "Sign out", "item": [SIGN_OUT]})
    return {
        "info": {"_postman_id": str(uuid.uuid5(uuid.NAMESPACE_URL, "teampulse-api")),
                 "name": "TeamPulse API",
                 "description": "Every public endpoint of TeamPulse, through web-bff on one origin.\n\n"
                                "1. Start the local stack (`./deployment/local/start.sh`).\n"
                                "2. Run the **Sign in** folder (demo admin by default; change `email`).\n"
                                "3. Call anything. Writes get `X-XSRF-TOKEN` automatically.\n\n"
                                "Path variables default to a nil UUID: replace them with real ids "
                                "(e.g. from a list call). Generated by deployment/local/scripts/api_docs.py.",
                 "schema": "https://schema.getpostman.com/json/collection/v2.1.0/collection.json"},
        "event": [{"listen": "prerequest", "script": {"type": "text/javascript", "exec": COLLECTION_PRE_REQUEST}},
                  {"listen": "test", "script": {"type": "text/javascript", "exec": COLLECTION_TEST}}],
        "variable": [{"key": k, "value": v} for k, v in variables.items()],
        "item": folders,
    }


def environment():
    return {"id": str(uuid.uuid5(uuid.NAMESPACE_URL, "teampulse-local-env")), "name": "TeamPulse local",
            "values": [{"key": "baseUrl", "value": "http://localhost:5173", "enabled": True},
                       {"key": "email", "value": "admin@teampulse.local", "enabled": True},
                       {"key": "password", "value": "TeamPulse@2026", "enabled": True}]}


# ---------------------------------------------------------------- endpoint reference
def endpoints_md(specs):
    lines = ["# API endpoint reference", "",
             "Generated from the services' OpenAPI specs by `deployment/local/scripts/api_docs.py` — do not edit by "
             "hand. How to call the API: [README.md](README.md).", ""]
    total = 0
    for (service, _, title, owns), spec in specs:
        ops = [(p, m, o) for p, item in sorted(spec.get("paths", {}).items())
               for m, o in item.items() if m in ("get", "post", "put", "patch", "delete")]
        total += len(ops)
        lines += [f"## {title} — {len(ops)} endpoints", "", owns + f". Spec: [openapi/{service}.json](openapi/{service}.json)", "",
                  "| Method | Path | Group | Summary |", "|---|---|---|---|"]
        for p, m, o in ops:
            summary = (o.get("summary") or o.get("operationId") or "").replace("|", "\\|")
            lines.append(f"| `{m.upper()}` | `{p}` | {', '.join(o.get('tags', []))} | {summary} |")
        lines.append("")
    lines.insert(4, f"**{total} endpoints** across {len(specs)} specs.\n")
    return "\n".join(lines)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--docker", default="docker", help='how to call the Docker CLI (default "docker")')
    args = ap.parse_args()

    (OUT / "openapi").mkdir(parents=True, exist_ok=True)
    (OUT / "postman").mkdir(parents=True, exist_ok=True)
    specs = []
    for service, port, title, owns in SERVICES:
        spec = normalise(fetch_spec(args.docker, service, port), title, owns)
        (OUT / "openapi" / f"{service}.json").write_text(json.dumps(spec, indent=2) + "\n", encoding="utf-8", newline="\n")
        specs.append(((service, port, title, owns), spec))
        print(f"openapi/{service}.json: {len(spec.get('paths', {}))} paths")
    bff = bff_spec()
    (OUT / "openapi" / "web-bff.json").write_text(json.dumps(bff, indent=2) + "\n", encoding="utf-8", newline="\n")
    all_specs = [(("web-bff", 8088, "web-bff (session)", "Sign-in, session, sign-out"), bff)] + specs
    (OUT / "postman" / "TeamPulse.postman_collection.json").write_text(
        json.dumps(postman(specs), indent=2) + "\n", encoding="utf-8", newline="\n")
    (OUT / "postman" / "TeamPulse-local.postman_environment.json").write_text(
        json.dumps(environment(), indent=2) + "\n", encoding="utf-8", newline="\n")
    (OUT / "endpoints.md").write_text(endpoints_md(all_specs) + "\n", encoding="utf-8", newline="\n")
    print("postman/TeamPulse.postman_collection.json, postman/TeamPulse-local.postman_environment.json, endpoints.md")


if __name__ == "__main__":
    main()
