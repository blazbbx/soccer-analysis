#!/bin/bash
# Open team chat connections (SSE) in steps, with a probe load of ordinary page loads at every step.
# Needs the environment of ../setup.sh and the chat users:
#   python ../create_users.py http://localhost:9180 ../users-sse.json sse
# Results: out-sse/ (step-N.json from sse_hold.mjs, k6 summaries, backend samples).
SSE="$(cd "$(dirname "$0")" && pwd -W 2>/dev/null || pwd)"
LOAD="$SSE/.."
OUT="${OUT:-$LOAD/out-sse}"
STEPS="${STEPS:-1000,2000,4000,8000,10000}"
PROBE_VUS="${PROBE_VUS:-200}"
PROBE_TIME="${PROBE_TIME:-60s}"
SSE_USERS="${SSE_USERS:-users-sse.json}"
SSE_TOKENS="${SSE_TOKENS:-tokens-sse.json}"
mkdir -p "$OUT"
rm -f "$OUT"/step-*

k6run() {
  MSYS_NO_PATHCONV=1 docker run --rm --name perf-k6 --network perf-net --cpus=2 \
    -v "$LOAD:/scripts:ro" -v "$OUT:/out" -w /scripts grafana/k6:latest \
    run -q -e VUS="$1" -e DURATION="$2" -e LABEL="$3" load.js > "$OUT/k6-$3.log" 2>&1
}

# Backend CPU and memory, its threads and open files (sockets count as files), and the database CPU.
sample() {
  while true; do
    t=$(date +%T)
    docker stats --no-stream --format '{{.Name}};{{.CPUPerc}};{{.MemUsage}}' perf-backend perf-db perf-sse 2>/dev/null \
      | sed "s/^/$t;/"
    echo "$t;threads;$(docker exec perf-backend sh -c 'grep Threads /proc/1/status | tr -dc 0-9; echo -n " "; ls /proc/1/fd | wc -l')"
    sleep 5
  done
}

echo "tokens $(date +%T)"
python -I "$LOAD/get_tokens.py" http://localhost:9180 "$LOAD/users.json" "$LOAD/tokens.json" || exit 1
python -I "$LOAD/get_tokens.py" http://localhost:9180 "$LOAD/$SSE_USERS" "$LOAD/$SSE_TOKENS" || exit 1

echo "warm-up $(date +%T)"
k6run 50 1m sse-warmup

echo "step 0 $(date +%T)"
sample > "$OUT/stats-step-0.csv" & S=$!
k6run "$PROBE_VUS" "$PROBE_TIME" "sse-step-0"
kill $S 2>/dev/null

docker rm -f perf-sse >/dev/null 2>&1
MSYS_NO_PATHCONV=1 docker run -d --name perf-sse --network perf-net --cpus=2 --ulimit nofile=65536:65536 \
  -e STEPS="$STEPS" -e TOKENS="/scripts/$SSE_TOKENS" -v "$LOAD:/scripts:ro" -v "$OUT:/out" node:22-alpine node /scripts/sse/sse_hold.mjs >/dev/null

IFS=',' read -ra LEVELS <<< "$STEPS"
for n in "${LEVELS[@]}"; do
  until [ -f "$OUT/step-$n.ready" ]; do
    docker ps -q -f name=perf-sse | grep -q . || { echo "perf-sse stopped"; docker logs perf-sse | tail -20; exit 1; }
    sleep 2
  done
  echo "step $n $(date +%T) $(tr -d '\n ' < "$OUT/step-$n.ready" | cut -c1-200)"
  sample > "$OUT/stats-step-$n.csv" & S=$!
  # One heartbeat round at least before the probe, so the open connections are in their steady state.
  sleep 30
  k6run "$PROBE_VUS" "$PROBE_TIME" "sse-step-$n"
  kill $S 2>/dev/null
  touch "$OUT/step-$n.done"
done

until [ -f "$OUT/step-${LEVELS[-1]}.json" ]; do sleep 2; done
docker logs perf-sse > "$OUT/sse-hold.log" 2>&1
docker logs perf-backend --since 2h 2>&1 | grep -E " (WARN|ERROR) " | grep -vE "SpringDoc|Medical storage" > "$OUT/backend-warn.log"
sleep 5
docker rm -f perf-sse >/dev/null
echo "done $(date +%T)"
