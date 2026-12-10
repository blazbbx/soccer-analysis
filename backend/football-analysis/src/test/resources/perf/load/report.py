# -*- coding: utf-8 -*-
"""Collects the k6 summaries and the docker stats samples of every step into report.md."""
import csv
import glob
import json
import os
import re
import sys

OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "out")
PAGES = ["me_views", "my_teams", "children", "events", "event_detail", "chat", "matches", "clips", "cups",
         "club_teams", "club_users"]


def mib(text):
    num, unit = re.match(r"([\d.]+)\s*([KMG]i?B)", text).groups()
    return float(num) * {"KiB": 1 / 1024, "MiB": 1, "GiB": 1024, "KB": 1 / 1000, "MB": 1, "GB": 1000}[unit]


def stats(vus):
    rows = {"perf-backend": [], "perf-db": []}
    path = os.path.join(OUT, f"stats-vus{vus}.csv")
    if not os.path.exists(path):
        return None
    with open(path, encoding="utf-8") as f:
        for line in csv.reader(f, delimiter=";"):
            if len(line) < 4 or line[1] not in rows:
                continue
            rows[line[1]].append((float(line[2].rstrip("%")), mib(line[3].split("/")[0])))
    # The first and last samples fall on the ramp, so the middle of the step is averaged.
    def summary(samples):
        mid = samples[2:-2] or samples
        return (sum(c for c, _ in mid) / len(mid), max(c for c, _ in mid), max(m for _, m in mid)) if mid else None
    return {k: summary(v) for k, v in rows.items()}


steps = sorted(int(re.search(r"vus(\d+)", p).group(1)) for p in glob.glob(os.path.join(OUT, "summary-vus*.json")))
lines = ["# Terheléses mérés eredményei", "",
         "| VU | kérés/s | medián ms | p95 ms | p99 ms | max ms | hibaarány | backend CPU átl./max % | DB CPU átl./max % | backend mem MiB |",
         "|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|"]
per_page = {}
for v in steps:
    m = json.load(open(os.path.join(OUT, f"summary-vus{v}.json"), encoding="utf-8"))["metrics"]
    d = m["http_req_duration"]["values"]
    s = stats(v) or {}
    be, db = s.get("perf-backend"), s.get("perf-db")
    lines.append(
        f"| {v} | {m['http_reqs']['values']['rate']:.1f} | {d['med']:.1f} | {d['p(95)']:.1f} | {d['p(99)']:.1f} | {d['max']:.0f} | "
        f"{m['http_req_failed']['values']['rate'] * 100:.2f}% | "
        + (f"{be[0]:.0f} / {be[1]:.0f}" if be else "-") + " | "
        + (f"{db[0]:.0f} / {db[1]:.0f}" if db else "-") + " | "
        + (f"{be[2]:.0f}" if be else "-") + " |")
    for p in PAGES:
        key = f"http_req_duration{{page:{p}}}"
        if key in m:
            per_page.setdefault(p, {})[v] = m[key]["values"]

lines += ["", "## Oldalanként: medián / p95 (ms)", "",
          "| oldal | " + " | ".join(f"{v} VU" for v in steps) + " |",
          "|---|" + "---:|" * len(steps)]
for p in PAGES:
    if p in per_page:
        lines.append(f"| {p} | " + " | ".join(
            f"{per_page[p][v]['med']:.0f} / {per_page[p][v]['p(95)']:.0f}" if v in per_page[p] else "-" for v in steps) + " |")

text = "\n".join(lines) + "\n"
open(os.path.join(OUT, "report.md"), "w", encoding="utf-8").write(text)
print(text)
