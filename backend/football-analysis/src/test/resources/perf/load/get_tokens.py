"""Logs every load test user in once and writes tokens.json, so the k6 run itself holds no login.

The perf realm gives a token for an hour, longer than the whole run.
"""
import json
import sys
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor

KC = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:9180"
USERS = sys.argv[2] if len(sys.argv) > 2 else "users.json"
OUT = sys.argv[3] if len(sys.argv) > 3 else "tokens.json"

data = json.load(open(USERS, encoding="utf-8"))


def login(u):
    body = urllib.parse.urlencode({"grant_type": "password", "client_id": "football-web-client",
                                   "username": u["username"], "password": data["password"]}).encode()
    req = urllib.request.Request(f"{KC}/realms/football-realm/protocol/openid-connect/token", data=body,
                                 headers={"Content-Type": "application/x-www-form-urlencoded"}, method="POST")
    with urllib.request.urlopen(req) as resp:
        return {**u, "token": json.loads(resp.read())["access_token"]}


with ThreadPoolExecutor(max_workers=8) as pool:
    tokens = list(pool.map(login, data["users"]))
json.dump(tokens, open(OUT, "w", encoding="utf-8"))
print("tokens", len(tokens))
