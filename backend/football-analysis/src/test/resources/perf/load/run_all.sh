#!/bin/bash
# Runs the load steps one after the other. Meanwhile it samples the containers' CPU and memory and the
# database connections, and after every step it saves the SQL statements that took the most time.
SP="$(cd "$(dirname "$0")" && pwd -W)"
OUT="${OUT:-$SP/out}"
mkdir -p "$OUT"
STEPS="${STEPS:-25 50 100 200 400 800 1600 3200}"
DURATION="${DURATION:-2m}"
K6_CPUS="${K6_CPUS:-4}"

psqlc() { docker exec perf-db psql -U postgres -d football_db -tAF';' -c "$1"; }

k6run() {
  MSYS_NO_PATHCONV=1 docker run --rm --name perf-k6 --network perf-net --cpus="$K6_CPUS" \
    -v "$SP:/scripts:ro" -v "$OUT:/out" -w /scripts grafana/k6:latest \
    run -q -e VUS="$1" -e DURATION="$2" -e LABEL="$3" load.js > "$OUT/k6-$3.log" 2>&1
}

echo "tokens $(date +%T)"
python -I "$SP/get_tokens.py" http://localhost:9180 "$SP/users.json" "$SP/tokens.json" || exit 1

echo "warm-up $(date +%T)"
k6run 50 1m warmup

for v in $STEPS; do
  echo "step $v VUs $(date +%T)"
  psqlc "select pg_stat_statements_reset()" > /dev/null
  ( while true; do
      docker stats --no-stream --format '{{.Name}};{{.CPUPerc}};{{.MemUsage}}' perf-backend perf-db perf-k6 \
        | sed "s/^/$(date +%T);/"
      sleep 5
    done ) > "$OUT/stats-vus$v.csv" 2>/dev/null &
  STATS=$!
  # The backend's connections by state and wait type: all 10 busy for long means the pool is the limit.
  ( while true; do
      psqlc "select to_char(now(),'HH24:MI:SS'), state, coalesce(wait_event_type,'-'), count(*)
             from pg_stat_activity
             where datname = 'football_db' and backend_type = 'client backend' and pid <> pg_backend_pid()
             group by 2, 3"
      sleep 2
    done ) > "$OUT/conn-vus$v.csv" 2>/dev/null &
  CONN=$!
  k6run "$v" "$DURATION" "vus$v"
  kill $STATS $CONN 2>/dev/null
  psqlc "select calls, round(total_exec_time::numeric, 1), round(mean_exec_time::numeric, 3), rows,
                left(regexp_replace(query, '\s+', ' ', 'g'), 400)
         from pg_stat_statements
         where query not ilike '%pg_stat%'
         order by total_exec_time desc limit 25" > "$OUT/sql-vus$v.csv"
  sleep 10
done
echo "done $(date +%T)"
