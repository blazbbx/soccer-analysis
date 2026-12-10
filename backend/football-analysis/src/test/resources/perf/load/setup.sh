#!/bin/bash
# Starts the load test environment next to an already built perf-db (docs/funkciok/lekerdezesek/teljesitmenymeres.md):
# its own network, Keycloak, RabbitMQ, MinIO and backend, so nothing touches the dev containers.
# Run it from this folder, with the backend image built from the code to measure (docker compose build football-analysis).
set -e
SP="$(cd "$(dirname "$0")" && pwd -W 2>/dev/null || pwd)"
IMAGE="${IMAGE:-soccer-analysis-football-analysis:latest}"

docker network create perf-net >/dev/null 2>&1 || true
docker network connect perf-net perf-db 2>/dev/null || true
docker update --cpus=4 perf-db >/dev/null

python -I "$SP/make_realm.py" "$SP/../../../../../../../keycloak-config/football-realm-realm.json" "$SP/perf-realm.json"
MSYS_NO_PATHCONV=1 docker run -d --name perf-keycloak --network perf-net -p 9180:8080 \
  -e KC_BOOTSTRAP_ADMIN_USERNAME=admin -e KC_BOOTSTRAP_ADMIN_PASSWORD=admin \
  -e SERVER_HOST=localhost -e KEYCLOAK_ADMIN_CLIENT_SECRET=M4Yl0gIvqOL02OSfB6eHgkM9NNersMHH \
  -e KEYCLOAK_PASSWORD_POLICY='length(4)' \
  -v "$SP/perf-realm.json:/opt/keycloak/data/import/football-realm-realm.json:ro" \
  quay.io/keycloak/keycloak:26.5.2 start-dev --import-realm --hostname=http://localhost:9180
MSYS_NO_PATHCONV=1 docker run -d --name perf-rabbit --network perf-net \
  -e RABBITMQ_DEFAULT_USER=admin -e RABBITMQ_DEFAULT_PASS=password rabbitmq:3-management-alpine
MSYS_NO_PATHCONV=1 docker run -d --name perf-minio --network perf-net \
  -e MINIO_ROOT_USER=SPRING_BOOT_USER -e MINIO_ROOT_PASSWORD=dev-only-medical-app-secret minio/minio:latest server /data

echo "waiting for Keycloak"
until curl -sf http://localhost:9180/realms/football-realm/.well-known/openid-configuration >/dev/null; do sleep 3; done
python -I "$SP/create_users.py" http://localhost:9180 "$SP/users.json"

# The schema comes from psql, not Flyway, so Flyway is off. The issuer is the host URL Keycloak puts in the tokens.
MSYS_NO_PATHCONV=1 docker run -d --name perf-backend --network perf-net -p 8180:8080 --cpus=4 --memory=2g \
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://perf-db:5432/football_db \
  -e SPRING_DATASOURCE_USERNAME=postgres -e SPRING_DATASOURCE_PASSWORD=x -e SPRING_FLYWAY_ENABLED=false \
  -e RABBITMQ_HOST=perf-rabbit -e MINIO_HOST=perf-minio -e MINIO_PUBLIC_HOST=localhost \
  -e MINIO_ACCESS_KEY=SPRING_BOOT_USER -e MINIO_SECRET_KEY=dev-only-medical-app-secret \
  -e KEYCLOAK_HOST=perf-keycloak -e KEYCLOAK_PORT=8080 \
  -e KEYCLOAK_ISSUER_URI=http://localhost:9180/realms/football-realm \
  -e KEYCLOAK_JWK_SET_URI=http://perf-keycloak:8080/realms/football-realm/protocol/openid-connect/certs \
  -e TZ=Europe/Budapest -e APP_TIME_ZONE=Europe/Budapest -e JAVA_TOOL_OPTIONS=-Duser.timezone=Europe/Budapest \
  "$IMAGE"
echo "waiting for the backend"
until docker logs perf-backend 2>&1 | grep -q "Started FootballAnalysisApplication"; do sleep 3; done
echo "ready: bash run_all.sh"
