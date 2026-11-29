"""
Minimal browser-like client for the local stack (standard library only), shared by smoke-test.py and
seed-demo.py. It signs in exactly like a person does: web-bff starts the OIDC authorization-code flow, the
browser lands on identity-service's login page, the email + password form is posted (with its CSRF token),
and the BFF finishes the code exchange and sets its session cookie. Tokens never reach this client.
"""
import html
import http.cookiejar
import json
import re
import urllib.error
import urllib.parse
import urllib.request

BACKEND_PATHS = ("/bff/", "/api/", "/auth/")  # anything else is the SPA, which API calls don't need
CSRF_FIELD = re.compile(r'name="_csrf" value="([^"]+)"')


class _StopAtSpa(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if not urllib.parse.urlparse(newurl).path.startswith(BACKEND_PATHS):
            return None
        return super().redirect_request(req, fp, code, msg, headers, newurl)


class LoginFailed(Exception):
    pass


class Client:
    def __init__(self, bff="http://localhost:5173"):
        self.bff = bff.rstrip("/")
        self.jar = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar), _StopAtSpa())

    def cookie(self, name):
        return next((c.value for c in self.jar if c.name == name), None)

    def login(self, email, password):
        """Full sign-in through the login page; raises LoginFailed with the page's reason."""
        with self.opener.open(self.bff + "/bff/login", timeout=30) as r:
            page, login_url = r.read().decode(errors="replace"), r.geturl()
        token = CSRF_FIELD.search(page)
        if not token:
            raise LoginFailed(f"no login form at {login_url}")
        form = urllib.parse.urlencode({"_csrf": html.unescape(token.group(1)), "email": email,
                                       "password": password}).encode()
        try:
            with self.opener.open(urllib.request.Request(urllib.parse.urljoin(login_url, "/auth/login"), data=form),
                                  timeout=30) as r:
                landed = r.geturl()
        except urllib.error.HTTPError as e:
            if e.code not in (301, 302, 303):  # the final redirect to the SPA ends the flow
                raise
            landed = e.headers.get("Location", "")
        if "/auth/login" in landed and "error" in landed:
            raise LoginFailed("locked" if "locked" in landed else "email or password rejected")
        status, _, _ = self.call("GET", "/bff/me")
        if status != 200:
            raise LoginFailed(f"/bff/me answered {status} after sign-in")

    def call(self, method, path, body=None, headers=None):
        """Returns (status, parsed JSON or text, response headers); never raises for HTTP errors."""
        data = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(self.bff + path, data=data, method=method)
        req.add_header("Accept", "application/json, application/problem+json")
        if data is not None:
            req.add_header("Content-Type", "application/json")
        if method not in ("GET", "HEAD") and self.cookie("XSRF-TOKEN"):
            req.add_header("X-XSRF-TOKEN", self.cookie("XSRF-TOKEN"))
        for k, v in (headers or {}).items():
            req.add_header(k, v)
        try:
            with self.opener.open(req, timeout=30) as r:
                return r.status, _parse(r.read()), dict(r.headers)
        except urllib.error.HTTPError as e:
            return e.code, _parse(e.read()), dict(e.headers)


def _parse(raw):
    if not raw:
        return None
    try:
        return json.loads(raw)
    except ValueError:
        return raw.decode(errors="replace")[:300]
