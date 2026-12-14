#!/usr/bin/env python3
import csv
import math
import statistics
import sys
from collections import defaultdict
from pathlib import Path

result_dir = Path(sys.argv[1])
metrics_path = result_dir / "metrics.tsv"
rows = list(csv.DictReader(metrics_path.open(encoding="utf-8"), delimiter="\t"))
groups = defaultdict(list)
notes = defaultdict(set)
statuses = defaultdict(set)
for row in rows:
    key = (row["category"], row["target"], row["metric"], row["unit"], row["direction"])
    statuses[key].add(row["status"])
    if row["note"]:
        notes[key].add(row["note"])
    try:
        value = float(row["value"])
        if math.isfinite(value):
            groups[key].append(value)
    except ValueError:
        pass

summary_rows = []
for key in sorted(set(groups) | set(statuses)):
    values = groups.get(key, [])
    status = "OK" if statuses[key] == {"OK"} else "+".join(sorted(statuses[key]))
    summary_rows.append({
        "category": key[0], "target": key[1], "metric": key[2],
        "unit": key[3], "direction": key[4], "status": status,
        "samples": len(values),
        "median": f"{statistics.median(values):.6g}" if values else "",
        "mean": f"{statistics.fmean(values):.6g}" if values else "",
        "min": f"{min(values):.6g}" if values else "",
        "max": f"{max(values):.6g}" if values else "",
        "note": "; ".join(sorted(notes[key])),
    })

fields = ["category", "target", "metric", "unit", "direction", "status", "samples", "median", "mean", "min", "max", "note"]
with (result_dir / "summary.csv").open("w", newline="", encoding="utf-8") as handle:
    writer = csv.DictWriter(handle, fieldnames=fields)
    writer.writeheader()
    writer.writerows(summary_rows)

with (result_dir / "summary.md").open("w", encoding="utf-8") as handle:
    handle.write("# Benchmark summary\n\n")
    handle.write("| Category | Target | Metric | Median | Unit | Samples | Status | Note |\n")
    handle.write("|---|---|---|---:|---|---:|---|---|\n")
    for row in summary_rows:
        note = row["note"].replace("|", "\\|")
        handle.write(f"| {row['category']} | {row['target']} | {row['metric']} | {row['median']} | {row['unit']} | {row['samples']} | {row['status']} | {note} |\n")

print(result_dir / "summary.md")
