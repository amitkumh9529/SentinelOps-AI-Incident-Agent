#!/usr/bin/env python3
"""
SentinelOps Grounding Checker — verifies that every [metric: ...] and [log: "..."]
citation in an incident's analysis_detail exists verbatim in the retrieved telemetry
(context_snapshot, falling back to related_metrics / related_logs).

Usage:
  python3 docs/eval/check_grounding.py --ids 1,2,3
  python3 docs/eval/check_grounding.py --latest 10
"""
import argparse
import json
import os
import re
import subprocess

PG_CONTAINER = os.environ.get("PG_CONTAINER", "sentinelops-postgres")
PG_USER = os.environ.get("PG_USER", "sentinelops")
PG_DB = os.environ.get("PG_DB", "sentinelops")

METRIC_RE = re.compile(r'\[metric:\s*([^\]]+)\]')
LOG_RE = re.compile(r'\[log:\s*"([^"]*)"\]')


def fetch_incident(iid):
    out = subprocess.run(
        ["docker", "exec", PG_CONTAINER, "psql", "-U", PG_USER, "-d", PG_DB,
         "-t", "-A", "-c",
         "SELECT row_to_json(t) FROM (SELECT id, alertname, confidence, related_metrics, "
         "related_logs, matched_runbooks, description, labels_json, context_snapshot, "
         "analysis_detail FROM incidents WHERE id=%d) t;" % iid],
        capture_output=True, text=True).stdout.strip()
    if not out:
        return None
    try:
        return json.loads(out)
    except Exception:
        return None


def fetch_latest_ids(limit):
    out = subprocess.run(
        ["docker", "exec", PG_CONTAINER, "psql", "-U", PG_USER, "-d", PG_DB,
         "-t", "-A", "-c",
         f"SELECT id FROM incidents ORDER BY id DESC LIMIT {int(limit)};"],
        capture_output=True, text=True).stdout.strip()
    return [int(line.strip()) for line in out.splitlines() if line.strip().isdigit()]


def grounding_context(inc):
    if inc["context_snapshot"] and inc["context_snapshot"].startswith("{"):
        try:
            snap = json.loads(inc["context_snapshot"])
            return snap.get("metrics", ""), snap.get("logs", ""), snap.get("runbooks", "")
        except Exception:
            pass
    return inc["related_metrics"] or "", inc["related_logs"] or "", inc["matched_runbooks"] or ""


def digits(s):
    return re.findall(r'\d+\.?\d*', s)


def check_metric(cite, metrics):
    nums = digits(cite)
    if not nums:
        return False
    return all(n in metrics for n in nums)


def check_log(cite, logs):
    return cite in logs


def analyze(iid):
    inc = fetch_incident(iid)
    if inc is None:
        return None
    metrics, logs, _ = grounding_context(inc)
    detail = inc["analysis_detail"] or ""
    mc = METRIC_RE.findall(detail)
    lc = LOG_RE.findall(detail)
    return {
        **inc,
        "detail": detail,
        "has_snapshot": bool(inc["context_snapshot"]),
        "metric_cites": len(mc),
        "metric_grounded": sum(1 for c in mc if check_metric(c, metrics)),
        "log_cites": len(lc),
        "log_grounded": sum(1 for c in lc if check_log(c, logs)),
    }


def main():
    ap = argparse.ArgumentParser(description="Verify SentinelOps citation grounding against context_snapshot.")
    ap.add_argument("--ids", default="", help="Comma-separated incident IDs")
    ap.add_argument("--latest", type=int, default=0, help="Audit the latest N incidents")
    args = ap.parse_args()

    ids = []
    if args.ids:
        ids.extend(int(x.strip()) for x in args.ids.split(",") if x.strip())
    if args.latest > 0:
        ids.extend(reversed(fetch_latest_ids(args.latest)))
    if not ids:
        ap.error("provide --ids or --latest N")

    print(f"{'id':<4} {'alertname':<16} {'conf':<5} {'snap':<5} {'mCite':<6} {'mGrd':<6} {'lCite':<6} {'lGrd':<6} analysis_detail (first 50 chars)")
    totals = {"m": [0, 0], "l": [0, 0]}
    for iid in ids:
        r = analyze(iid)
        if r is None:
            print(f"{iid:<4} NOT FOUND")
            continue
        totals["m"][0] += r["metric_cites"]
        totals["m"][1] += r["metric_grounded"]
        totals["l"][0] += r["log_cites"]
        totals["l"][1] += r["log_grounded"]
        print(f"{r['id']:<4} {r['alertname'][:15]:<16} {r['confidence']:<5} "
              f"{'Y' if r['has_snapshot'] else '-':<5} "
              f"{r['metric_cites']:<6} {r['metric_grounded']:<6} {r['log_cites']:<6} {r['log_grounded']:<6} "
              f"{r['detail'][:50]}")

    m_rate = f"{totals['m'][1] / totals['m'][0] * 100:.1f}%" if totals["m"][0] else "n/a"
    l_rate = f"{totals['l'][1] / totals['l'][0] * 100:.1f}%" if totals["l"][0] else "n/a"
    print("\n=== Grounding Summary ===")
    print(f"  Metric grounding: {totals['m'][1]}/{totals['m'][0]} ({m_rate})")
    print(f"  Log grounding:    {totals['l'][1]}/{totals['l'][0]} ({l_rate})")


if __name__ == "__main__":
    main()
