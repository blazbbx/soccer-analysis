# Terheléses mérés

A módszer és az eredmények: [docs/funkciok/lekerdezesek/terheleses-meres.md](../../../../../docs/funkciok/lekerdezesek/terheleses-meres.md).

Kell hozzá Docker, Python 3 és Git Bash. A k6 konténerben fut, telepíteni nem kell.

```bash
# 0. A perf adatbázis: a docs/funkciok/lekerdezesek/teljesitmenymeres.md 1-3. lépése (perf-db, kb. 7 perc).
#    A backend image a mérendő kódból: a repó gyökerében  docker compose build football-analysis

# 1. Környezet: perf-net hálózat, Keycloak 450 tesztfelhasználóval, RabbitMQ, MinIO, backend (4 CPU, 2 GB)
bash setup.sh

# 2. Mérés: tokenek, 1 perc bemelegítés, majd 25..3200 VU, lépcsőnként 2 perc (kb. 25 perc)
bash run_all.sh                       # vagy: STEPS="25 100 400" DURATION=1m bash run_all.sh

# 3. Összesítés
python report.py out

# 4. Takarítás
docker rm -f perf-k6 perf-backend perf-keycloak perf-rabbit perf-minio perf-db
docker network rm perf-net
```

| Fájl | Mit csinál |
|---|---|
| `make_realm.py` | a realm-export másolata: jelszavas tokenkérés a webes kliensen, 1 órás token |
| `create_users.py` | 450 tesztfelhasználó a perf adatbázis azonosítóival (`md5('parent:97')` stb.), és az admin kliens szolgáltatásfiókjának jogai |
| `get_tokens.py` | bejelentkezés a mérés előtt, így a k6 futásban nincs bejelentkezés |
| `load.js` | k6: szerepkörönkénti munkamenetek 1-3 s gondolkodási idővel, oldalankénti címkék |
| `run_all.sh` | a lépcsők egymás után; közben CPU-, memória- és kapcsolat-mintavétel, lépcsőnként a legdrágább SQL-ek |
| `report.py` | a lépcsők összesítése (`out/report.md`) |

## Nyitott chatkapcsolatok (SSE)

A `sse/` mappa a csapatchat nyitott kapcsolatait méri: hány chatet bír egy példány, és mi történik a korlátnál. Leírás és
eredmények: `docs/funkciok/lekerdezesek/chat-kapcsolatok-meres.md`.

```bash
python create_users.py http://localhost:9180 users-sse.json sse   # 10 000 chatfelhasználó, egyszer
bash sse/run_sse.sh                                               # STEPS=2000,4000 OUT=... felülírható
python sse/chart_sse.py <mappa>                                   # az ábra (PNG, SVG)
```

| Fájl | Mit csinál |
|---|---|
| `sse/sse_hold.mjs` | Node, külső csomag nélkül: lépcsőnként nyitja és tartja a chatkapcsolatokat, üzenetet küld, méri a célba érést, az életjelet és a hibákat |
| `sse/run_sse.sh` | tokenek, bemelegítés, lépcsőnként egy perc sima forgalom (`load.js`) és backend-mintavétel |
| `sse/chart_sse.py` | a mérés ábrája: felül a memória, alul az elbukott kérések |
