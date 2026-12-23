#!/bin/bash
# ============================================================
# SentinelOps - End-to-End Evaluation Runner
# Injects single, composite, and staggered faults into demo-app,
# waits for SentinelOps Agent analysis, and writes results to CSV.
#
# Usage: bash docs/eval/run_baseline.sh [output.csv] [all|single|composite]
# ============================================================

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
cd "$REPO_ROOT" || exit 1

OUT=${1:-docs/eval/eval_results.csv}
MODE=${2:-all}
PG_CONTAINER=${PG_CONTAINER:-sentinelops-postgres}
PG_USER=${PG_USER:-sentinelops}
PG_DB=${PG_DB:-sentinelops}

echo "time,fault,incident_id,alertname,status,confidence,prompt_tokens,completion_tokens,duration_ms,root_cause" > "$OUT"

alertname_for() {
  case $1 in
    error)      echo "HighErrorRate" ;;
    latency)    echo "HighLatency" ;;
    memory)     echo "HighMemoryUsage" ;;
    downstream) echo "HighErrorRate" ;;
  esac
}

settle() {
  echo ">>> [settle] waiting for firing alerts to clear..."
  local settled=0
  while [ $settled -lt 150 ]; do
    local firing
    firing=$(curl -s "http://localhost:9090/api/v1/alerts" | python3 -c "
import json,sys
try:
    data=json.load(sys.stdin)
    print(sum(1 for a in data['data']['alerts'] if a['state']=='firing'))
except Exception:
    print('-1')
" 2>/dev/null)
    if [ "$firing" = "0" ]; then
      echo ">>> [settle] alerts cleared (${settled}s)"
      break
    fi
    sleep 10; settled=$((settled+10))
  done
  sleep 30
}

run_case() {
  local fault=$1
  local wait_seconds=$2
  IFS='+' read -ra faults <<< "$fault"

  local alerts=()
  for f in "${faults[@]}"; do
    alerts+=("$(alertname_for "$f")")
  done

  settle

  local start_id
  start_id=$(docker exec "$PG_CONTAINER" psql -U "$PG_USER" -d "$PG_DB" -t -c "SELECT COALESCE(MAX(id),0) FROM incidents;" | tr -d ' \n')

  echo ">>> [$fault] injecting fault: ${faults[*]}"
  for f in "${faults[@]}"; do
    curl -s -X POST "http://localhost:8080/api/admin/fail/$f" > /dev/null
  done

  for f in "${faults[@]}"; do
    case $f in
      error)      (for i in $(seq 1 200); do curl -s -o /dev/null -X POST -H "Content-Type: application/json" -d '{"productId":1,"quantity":1}' http://localhost:8080/api/orders; sleep 0.3; done) & ;;
      latency)    (for i in $(seq 1 60); do curl -s -o /dev/null http://localhost:8080/api/products; sleep 0.2; done) & ;;
      downstream) (for i in $(seq 1 100); do curl -s -o /dev/null -X POST -H "Content-Type: application/json" -d '{"productId":1,"quantity":1}' http://localhost:8080/api/orders; sleep 0.5; done) & ;;
    esac
  done

  echo ">>> [$fault] waiting for SentinelOps analysis (expected: ${alerts[*]}, cap ${wait_seconds}s)..."
  local waited=0
  while [ $waited -lt $wait_seconds ]; do
    local missing=""
    for a in "${alerts[@]}"; do
      local cnt
      cnt=$(docker exec "$PG_CONTAINER" psql -U "$PG_USER" -d "$PG_DB" -t -c \
        "SELECT count(*) FROM incidents WHERE id > $start_id AND alertname='$a' AND status='COMPLETED';" 2>/dev/null | tr -d ' \n')
      [ "$cnt" = "0" ] && missing="$missing $a"
    done
    if [ -z "$missing" ]; then
      echo ">>> [$fault] all alerts analyzed (${waited}s)"
      break
    fi
    sleep 10; waited=$((waited+10))
  done

  curl -s -X POST http://localhost:8080/api/admin/fail/stop > /dev/null

  local rows_found=0
  for a in "${alerts[@]}"; do
    local row
    row=$(docker exec "$PG_CONTAINER" psql -U "$PG_USER" -d "$PG_DB" -t -c \
      "SELECT id||'|'||alertname||'|'||status||'|'||coalesce(confidence,0)||'|'||coalesce(prompt_tokens,0)||'|'||coalesce(completion_tokens,0)||'|'||coalesce(analysis_duration_ms,0)||'|'||replace(coalesce(root_cause_hypothesis,''),'|',' ') FROM incidents WHERE id > $start_id AND alertname='$a' AND status='COMPLETED' ORDER BY id DESC LIMIT 1;" 2>/dev/null | tr -d ' \t')
    if [ -n "$row" ]; then
      echo "$(date +%H:%M:%S),$fault,$row" >> "$OUT"
      echo ">>> [$fault/$a] DONE -> $row"
      rows_found=$((rows_found+1))
    else
      echo ">>> [$fault/$a] TIMEOUT"
    fi
  done
  [ $rows_found -eq 0 ] && echo "$(date +%H:%M:%S),$fault,TIMEOUT,,,,,," >> "$OUT"
  sleep 5
}

run_healthy() {
  local wait_seconds=$1
  settle
  local start_id
  start_id=$(docker exec "$PG_CONTAINER" psql -U "$PG_USER" -d "$PG_DB" -t -c "SELECT COALESCE(MAX(id),0) FROM incidents;" | tr -d ' \n')
  echo ">>> [healthy-baseline] sending synthetic alert (no fault injected)"
  curl -s -X POST "http://localhost:8081/api/alert/test?alertname=HealthyCheck&severity=warning&service=demo-app" > /dev/null
  local waited=0
  while [ $waited -lt $wait_seconds ]; do
    local cnt
    cnt=$(docker exec "$PG_CONTAINER" psql -U "$PG_USER" -d "$PG_DB" -t -c \
      "SELECT count(*) FROM incidents WHERE id > $start_id AND alertname='HealthyCheck' AND status='COMPLETED';" 2>/dev/null | tr -d ' \n')
    [ "$cnt" != "0" ] && break
    sleep 10; waited=$((waited+10))
  done
  local row
  row=$(docker exec "$PG_CONTAINER" psql -U "$PG_USER" -d "$PG_DB" -t -c \
    "SELECT id||'|'||alertname||'|'||status||'|'||coalesce(confidence,0)||'|'||coalesce(prompt_tokens,0)||'|'||coalesce(completion_tokens,0)||'|'||coalesce(analysis_duration_ms,0)||'|'||replace(coalesce(root_cause_hypothesis,''),'|',' ') FROM incidents WHERE id > $start_id AND alertname='HealthyCheck' AND status='COMPLETED' ORDER BY id DESC LIMIT 1;" 2>/dev/null | tr -d ' \t')
  if [ -n "$row" ]; then
    echo "$(date +%H:%M:%S),healthy-baseline,$row" >> "$OUT"
    echo ">>> [healthy-baseline] DONE -> $row"
  else
    echo "$(date +%H:%M:%S),healthy-baseline,TIMEOUT,,,,,," >> "$OUT"
    echo ">>> [healthy-baseline] TIMEOUT"
  fi
}

run_staggered() {
  local first=$1 second=$2 wait=$3
  echo ">>> [staggered $first -> $second] phase 1: $first"
  run_case "$first" "$wait"
  echo ">>> [staggered $first -> $second] phase 2: $second"
  run_case "$second" "$wait"
}

if [ "$MODE" = "all" ]; then
  run_healthy 180
  run_staggered error latency 420
  run_staggered downstream error 420
fi

if [ "$MODE" != "composite" ]; then
  run_case error 180
  run_case latency 180
  run_case memory 420
  run_case downstream 240
fi

if [ "$MODE" != "single" ]; then
  run_case error+latency 420
  run_case latency+memory 600
  run_case error+memory 600
  run_case downstream+latency 420
  run_case downstream+memory 600
fi

echo "=== Evaluation complete: $OUT ==="
cat "$OUT"
