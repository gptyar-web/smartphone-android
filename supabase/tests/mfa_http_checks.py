"""Real local GoTrue MFA and admin Edge Function checks, never against production."""
import base64
import hashlib
import hmac
import json
import os
import secrets
import struct
import time
import urllib.error
import urllib.request
from urllib.parse import urlparse

base = os.environ["API_URL"].rstrip("/")
if base != "http://127.0.0.1:54321":
    raise RuntimeError("Only the ephemeral local CI API is permitted")
anon = os.environ["ANON_KEY"]
service = os.environ["SERVICE_ROLE_KEY"]

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None

opener = urllib.request.build_opener(NoRedirect(), urllib.request.ProxyHandler({}))

def request(path, payload=None, token=None, key=None, expected=(200,), method="POST"):
    if not path.startswith(("/auth/v1/", "/rest/v1/", "/functions/v1/")):
        raise RuntimeError("Invalid local API path")
    data = None if payload is None else json.dumps(payload).encode()
    headers = {"apikey": key or anon, "Authorization": "Bearer " + (token or key or anon),
               "Content-Type": "application/json", "Prefer": "return=minimal"}
    req = urllib.request.Request(base + path, data=data, headers=headers, method=method)
    try:
        with opener.open(req, timeout=30) as res:
            status, body = res.status, res.read(1024 * 1024)
    except urllib.error.HTTPError as error:
        status, body = error.code, error.read(1024 * 1024)
    # Never print tokens, TOTP secrets, passwords or full response bodies.
    assert status in expected, (method, path.split("?")[0], status, expected)
    return json.loads(body) if body else {}

def claims(token):
    segment = token.split(".")[1]
    return json.loads(base64.urlsafe_b64decode(segment + "=" * (-len(segment) % 4)))

def totp(secret, counter):
    key = base64.b32decode(secret.upper() + "=" * (-len(secret) % 8))
    digest = hmac.new(key, struct.pack(">Q", counter), hashlib.sha1).digest()
    offset = digest[-1] & 15
    return "%06d" % ((int.from_bytes(digest[offset:offset+4], "big") & 0x7fffffff) % 1000000)

def admin(action, token=None, expected=(200,), **fields):
    return request("/functions/v1/th-admin-users", {"action": action, **fields},
                   token=token, expected=expected)

suffix = secrets.token_hex(6)
username = "ci_owner_" + suffix
email = username + "@example.test"
password = "CI!" + secrets.token_urlsafe(24)
user = request("/auth/v1/admin/users", {"email": email, "password": password, "email_confirm": True},
               key=service, expected=(200, 201))
uid = user["id"]
request("/rest/v1/th_admins", {"user_id": uid, "username": username, "role": "owner", "mfa_required": True},
        key=service, expected=(201,))
assert admin("login", expected=(401,), username=username, password="wrong-password")["error"] == "invalid_credentials"
first = admin("login", username=username, password=password)["access_token"]
assert claims(first)["sub"] == uid and claims(first)["aal"] == "aal1"
assert admin("list", token=first, expected=(403,))["error"] == "mfa_required"

factor = request("/auth/v1/factors", {"factor_type": "totp", "friendly_name": "CI authenticator"},
                 token=first, expected=(200, 201))
factor_id = factor["id"]
secret = factor["totp"]["secret"]
factor_path = "/auth/v1/factors/" + factor_id
# Avoid a TOTP time-boundary race and generate a code using only the ephemeral factor.
if time.time() % 30 > 25:
    time.sleep(6)
challenge = request(factor_path + "/challenge", {}, token=first)["id"]
code = totp(secret, int(time.time()) // 30)
verified = request(factor_path + "/verify", {"challenge_id": challenge, "code": code}, token=first)
second = verified["access_token"]
assert claims(second)["sub"] == uid and claims(second)["aal"] == "aal2"
result = admin("list", token=second)
assert result["success"] and any(row["user_id"] == uid for row in result["admins"])
# A forged claim cannot be substituted for an Auth-verified session.
header, payload, signature = first.split(".")
fake_claims = claims(first)
fake_claims["aal"] = "aal2"
forged = header + "." + base64.urlsafe_b64encode(json.dumps(fake_claims).encode()).decode().rstrip("=") + "." + signature
assert admin("list", token=forged, expected=(401,))["error"] == "invalid_session"
# A freshly password-authenticated session still requires the second factor.
fresh = admin("login", username=username, password=password)["access_token"]
assert claims(fresh)["aal"] == "aal1"
assert admin("list", token=fresh, expected=(403,))["error"] == "mfa_required"
print("PASS: real local Auth password login, TOTP enrollment and verification, AAL1 rejection, AAL2 owner access and forged JWT rejection", flush=True)
# The runner-local database is discarded by the existing workflow.
