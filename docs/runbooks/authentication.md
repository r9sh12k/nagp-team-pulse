# Runbook: Authentication failures surge

**Signal.** BFF/identity 401 rate, login failures, refresh failures.

**Steps**

1. Many lockouts at once (5 wrong passwords lock an account for 15 minutes): check identity logs for one source trying many emails (credential stuffing) and tighten the WAF rate rule; otherwise admins can reset and unlock in *Admin → People*.
2. JWKS errors after a key rotation: confirm the new key was published ≥ 24 h before activation (`teampulse.auth.active-key-id`).
3. A spike from one IP range may be an attack: check WAF sampled requests.

**After the incident.** Record the timeline and the fix in the incident log; update this runbook if a step was missing.
