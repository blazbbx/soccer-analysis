"""Writes perf-realm.json, the load test copy of the realm export (keycloak-config/football-realm-realm.json).

Two changes, both on the Keycloak side only: the web client also takes the password grant, because a load
generator cannot do the browser's PKCE login, and an access token lasts an hour, so it outlives the run.
The tokens themselves (issuer, client, roles) are the same as after a real login. The export's users (the
admin client's service account) are left out: create_users.py gives that account its roles.
"""
import json
import sys

SRC = sys.argv[1] if len(sys.argv) > 1 else "../../../../../../../keycloak-config/football-realm-realm.json"
DST = sys.argv[2] if len(sys.argv) > 2 else "perf-realm.json"

realm = json.load(open(SRC, encoding="utf-8"))
realm.pop("users", None)
realm["accessTokenLifespan"] = 3600
realm["ssoSessionIdleTimeout"] = max(realm.get("ssoSessionIdleTimeout", 0), 7200)
realm["bruteForceProtected"] = False
for client in realm["clients"]:
    if client["clientId"] == "football-web-client":
        client["directAccessGrantsEnabled"] = True
json.dump(realm, open(DST, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print("wrote", DST)
