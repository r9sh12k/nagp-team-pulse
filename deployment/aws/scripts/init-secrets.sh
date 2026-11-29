#!/usr/bin/env bash
# Fills every EMPTY Secrets Manager secret of one environment with a generated value; never overwrites one that has
# a value and never prints a value. Run by the release pipeline after the secrets exist (phase 0), or by hand:
#
#   deployment/aws/scripts/init-secrets.sh dev
#
# Requires: aws CLI v2, openssl, python3 (standard library only).
set -euo pipefail
ENV="${1:?usage: init-secrets.sh <dev|staging|prod>}"
PREFIX="teampulse-${ENV}"

random() { openssl rand -base64 48 | tr -d '\n/+=' | cut -c1-"${1:-40}"; }

# RS256 signing key for identity-service as a JWK set (private) — {"keys":[{...}]}
jwk_set() {
  local pem; pem=$(mktemp)
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$pem" 2>/dev/null
  openssl rsa -in "$pem" -noout -text 2>/dev/null | python3 -c '
import base64, re, sys, uuid
text = sys.stdin.read()
def field(name):
    m = re.search(name + r":\s*((?:\s*[0-9a-f]{2}:?)+)", text)
    return int(re.sub(r"[\s:]", "", m.group(1)), 16)
def b64(n):
    return base64.urlsafe_b64encode(n.to_bytes((n.bit_length() + 7) // 8, "big")).rstrip(b"=").decode()
k = {"kty": "RSA", "use": "sig", "alg": "RS256", "kid": "tp-" + uuid.uuid4().hex[:12], "e": "AQAB",
     "n": b64(field("modulus")), "d": b64(field("privateExponent")), "p": b64(field("prime1")),
     "q": b64(field("prime2")), "dp": b64(field("exponent1")), "dq": b64(field("exponent2")),
     "qi": b64(field("coefficient"))}
import json; print(json.dumps({"keys": [k]}))'
  rm -f "$pem"
}

has_value() { aws secretsmanager get-secret-value --secret-id "$1" --query VersionId --output text >/dev/null 2>&1; }

fill() {  # secret-id generator...
  local id="$1"; shift
  if has_value "$id"; then echo "kept      $id"; return; fi
  aws secretsmanager put-secret-value --secret-id "$id" --secret-string "$("$@")" >/dev/null
  echo "generated $id"
}

fill "$PREFIX/origin-header"                 random 48
fill "$PREFIX/auth-signing-keys"             jwk_set
fill "$PREFIX/bff-client"                    random 48
fill "$PREFIX/client-event-tracking-service" random 48
fill "$PREFIX/client-insight-service"        random 48
fill "$PREFIX/participant-hmac"              random 64
fill "$PREFIX/bootstrap-admin-password"      random 20

for id in $(aws secretsmanager list-secrets --filters Key=name,Values="$PREFIX/db/" \
              --query 'SecretList[].Name' --output text); do
  fill "$id" random 40
done

echo
echo "First admin's password (bootstrap_admin_email): read it once, then change it in Profile → Password:"
echo "  aws secretsmanager get-secret-value --secret-id $PREFIX/bootstrap-admin-password --query SecretString --output text"
