"""Creates the load test users in the perf Keycloak, with the same ids as the perf database.

The perf database ids are md5(kind || ':' || n)::uuid (perf-data.sql). The script imports the users with
those ids, the matching client role and one shared password, and writes users.json for the k6 script.

    python create_users.py http://localhost:9180 users.json          # the 450 users of load.js
    python create_users.py http://localhost:9180 users-sse.json sse  # the 10 000 chat users of sse/
"""
import hashlib
import json
import sys
import urllib.parse
import urllib.request

KC = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:9180"
OUT = sys.argv[2] if len(sys.argv) > 2 else "users.json"
PLAN_NAME = sys.argv[3] if len(sys.argv) > 3 else "load"
PASSWORD = "perf-load-1"

# (kind in perf-data.sql, client role, how many, stride): spread over the teams instead of the first few.
PLANS = {}
PLANS["load"] = [
    ("parent", "parent", 150, 97),
    ("player", "player", 120, 149),
    ("coach", "coach", 60, 97),
    ("fan", "fan", 100, 197),
    ("club_admin", "club_admin", 20, 13),
]
# One open team chat each. Fans may not open a chat. Coach n coaches team 1 + (n - 1) % 3000, so the 6000
# coaches cover every team twice. Player n plays in team 1 + (n - 1) / 20, so every 5th covers teams 1-1000.
PLANS["sse"] = [
    ("coach", "coach", 6000, 1),
    ("player", "player", 4000, 5),
]
# 14 000 chat users for the run without Tomcat's connection limit: the "sse" users and every 5th player from 2.
PLANS["sse14"] = PLANS["sse"] + [
    ("player", "player", 4000, 5, 2),
]
PLAN = PLANS[PLAN_NAME]


def uid(kind, n):
    h = hashlib.md5(f"{kind}:{n}".encode()).hexdigest()
    return f"{h[0:8]}-{h[8:12]}-{h[12:16]}-{h[16:20]}-{h[20:32]}"


def call(method, url, data=None, token=None, form=False):
    headers = {}
    body = None
    if form:
        body = urllib.parse.urlencode(data).encode()
        headers["Content-Type"] = "application/x-www-form-urlencoded"
    elif data is not None:
        body = json.dumps(data).encode()
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    with urllib.request.urlopen(req) as resp:
        raw = resp.read()
        return json.loads(raw) if raw else None


def admin_token():
    # A master realm token lasts a minute, so a long import asks for a new one per batch.
    return call("POST", f"{KC}/realms/master/protocol/openid-connect/token",
                {"grant_type": "password", "client_id": "admin-cli", "username": "admin", "password": "admin"},
                form=True)["access_token"]

users, listing = [], []
for kind, role, count, stride, *start in PLAN:
    for k in range(count):
        n = (start[0] if start else 1) + k * stride
        email = f"{kind}{n}@perf.test"
        users.append({
            "id": uid(kind, n),
            "username": email,
            "email": email,
            "emailVerified": True,
            "enabled": True,
            "firstName": kind,
            "lastName": str(n),
            "credentials": [{"type": "password", "value": PASSWORD, "temporary": False}],
            "clientRoles": {"football-web-client": [role]},
        })
        listing.append({"kind": kind, "role": role.upper(), "n": n, "username": email})

added = skipped = 0
for i in range(0, len(users), 1000):
    result = call("POST", f"{KC}/admin/realms/football-realm/partialImport",
                  {"ifResourceExists": "SKIP", "users": users[i:i + 1000]}, token=admin_token())
    added += result.get("added", 0)
    skipped += result.get("skipped", 0)
print("added", added, "skipped", skipped)
admin = admin_token()

# The backend's admin client lists the platform admins through its service account. The export keeps that
# account's roles among its users, which make_realm.py leaves out, so they are given here.
A = f"{KC}/admin/realms/football-realm"
admin_client = call("GET", f"{A}/clients?clientId=football-admin-client", token=admin)[0]["id"]
service_user = call("GET", f"{A}/clients/{admin_client}/service-account-user", token=admin)["id"]
realm_management = call("GET", f"{A}/clients?clientId=realm-management", token=admin)[0]["id"]
roles = [call("GET", f"{A}/clients/{realm_management}/roles/{name}", token=admin)
         for name in ["view-users", "query-users", "manage-users", "view-clients", "query-clients"]]
call("POST", f"{A}/users/{service_user}/role-mappings/clients/{realm_management}", roles, token=admin)
print("service account roles set")

with open(OUT, "w", encoding="utf-8") as f:
    json.dump({"password": PASSWORD, "users": listing}, f, indent=1)
print("wrote", OUT, len(listing))
