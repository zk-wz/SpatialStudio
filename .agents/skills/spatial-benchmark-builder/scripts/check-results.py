#!/usr/bin/env python3
"""Validate SpatialStudio benchmark raw metrics and generated summaries."""

from __future__ import annotations

import argparse
import csv
import math
import re
import statistics
import sys
from collections import Counter, defaultdict
from datetime import datetime
from pathlib import Path


CATEGORIES = {"compute", "memory", "io", "graphics", "system"}
METRICS_FIELDS = [
    "timestamp",
    "category",
    "target",
    "metric",
    "value",
    "unit",
    "direction",
    "status",
    "note",
]
SUMMARY_FIELDS = [
    "category",
    "target",
    "metric",
    "unit",
    "direction",
    "status",
    "samples",
    "median",
    "mean",
    "min",
    "max",
    "note",
]
STATUSES = {"OK", "SKIPPED", "FAILED"}
DIRECTIONS = {"higher", "lower"}
TARGET_RE = re.compile(r"^[a-z0-9][a-z0-9-]*$")


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("result_directory", type=Path)
    parser.add_argument(
        "--allow-failed",
        action="store_true",
        help="accept FAILED metrics for an intentional failure-injection run",
    )
    return parser.parse_args()


def read_csv(path: Path, delimiter: str, errors: list[str]) -> tuple[list[str], list[dict[str, str]]]:
    try:
        with path.open(encoding="utf-8", newline="") as stream:
            reader = csv.DictReader(stream, delimiter=delimiter)
            fields = reader.fieldnames or []
            return fields, list(reader)
    except (OSError, csv.Error, UnicodeError) as exc:
        errors.append(f"cannot parse {path}: {exc}")
        return [], []


def valid_timestamp(value: str) -> bool:
    try:
        datetime.fromisoformat(value.replace("Z", "+00:00"))
        return "Z" in value or "+" in value[10:] or "-" in value[10:]
    except ValueError:
        return False


def main() -> int:
    args = parse_args()
    result_dir = args.result_directory.resolve()
    errors: list[str] = []
    required = ("environment.txt", "metrics.tsv", "summary.csv", "summary.md", "raw")
    for name in required:
        if not (result_dir / name).exists():
            errors.append(f"missing result artifact: {result_dir / name}")
    if errors:
        for error in errors:
            print(f"ERROR: {error}", file=sys.stderr)
        return 1

    environment = (result_dir / "environment.txt").read_text(
        encoding="utf-8", errors="replace"
    )
    for marker in ("suite_version=", "profile=", "started_utc="):
        if marker not in environment:
            errors.append(f"environment.txt missing {marker}")

    metric_fields, metrics = read_csv(result_dir / "metrics.tsv", "\t", errors)
    if metric_fields != METRICS_FIELDS:
        errors.append(
            f"metrics.tsv fields expected={METRICS_FIELDS} actual={metric_fields}"
        )
    if not metrics:
        errors.append("metrics.tsv contains no metric rows")

    groups: Counter[tuple[str, str, str, str, str]] = Counter()
    group_values: dict[tuple[str, str, str, str, str], list[float]] = defaultdict(list)
    group_statuses: dict[tuple[str, str, str, str, str], set[str]] = defaultdict(set)
    group_notes: dict[tuple[str, str, str, str, str], set[str]] = defaultdict(set)
    target_statuses: dict[tuple[str, str], set[str]] = defaultdict(set)
    failed_count = 0
    for line_number, row in enumerate(metrics, start=2):
        category = row.get("category", "")
        target = row.get("target", "")
        metric = row.get("metric", "")
        unit = row.get("unit", "")
        direction = row.get("direction", "")
        status = row.get("status", "")
        if category not in CATEGORIES:
            errors.append(f"metrics.tsv:{line_number}: unknown category {category!r}")
        if not TARGET_RE.fullmatch(target):
            errors.append(f"metrics.tsv:{line_number}: invalid target {target!r}")
        if not metric or not unit:
            errors.append(f"metrics.tsv:{line_number}: metric and unit must be non-empty")
        if direction not in DIRECTIONS:
            errors.append(f"metrics.tsv:{line_number}: invalid direction {direction!r}")
        if status not in STATUSES:
            errors.append(f"metrics.tsv:{line_number}: invalid status {status!r}")
        if status == "FAILED":
            failed_count += 1
        if not valid_timestamp(row.get("timestamp", "")):
            errors.append(f"metrics.tsv:{line_number}: invalid timestamp")
        try:
            value = float(row.get("value", ""))
            if not math.isfinite(value):
                raise ValueError("not finite")
        except ValueError:
            errors.append(f"metrics.tsv:{line_number}: value is not a finite number")
            value = None
        key = (category, target, metric, unit, direction)
        groups[key] += 1
        if value is not None:
            group_values[key].append(value)
        group_statuses[key].add(status)
        if row.get("note", ""):
            group_notes[key].add(row["note"])
        target_statuses[(category, target)].add(status)

    summary_fields, summaries = read_csv(result_dir / "summary.csv", ",", errors)
    if summary_fields != SUMMARY_FIELDS:
        errors.append(
            f"summary.csv fields expected={SUMMARY_FIELDS} actual={summary_fields}"
        )
    summary_groups: dict[tuple[str, str, str, str, str], dict[str, str]] = {}
    for line_number, row in enumerate(summaries, start=2):
        key = (
            row.get("category", ""),
            row.get("target", ""),
            row.get("metric", ""),
            row.get("unit", ""),
            row.get("direction", ""),
        )
        if key in summary_groups:
            errors.append(f"summary.csv:{line_number}: duplicate metric group {key}")
        summary_groups[key] = row
        try:
            samples = int(row.get("samples", ""))
        except ValueError:
            errors.append(f"summary.csv:{line_number}: samples is not an integer")
            continue
        if samples != groups.get(key, 0):
            errors.append(
                f"summary.csv:{line_number}: samples={samples} metrics={groups.get(key, 0)} for {key}"
            )
        statuses = group_statuses.get(key, set())
        expected_status = "OK" if statuses == {"OK"} else "+".join(sorted(statuses))
        if row.get("status", "") != expected_status:
            errors.append(
                f"summary.csv:{line_number}: status={row.get('status')!r} expected={expected_status!r} for {key}"
            )
        values = group_values.get(key, [])
        expected_stats = {
            "median": f"{statistics.median(values):.6g}" if values else "",
            "mean": f"{statistics.fmean(values):.6g}" if values else "",
            "min": f"{min(values):.6g}" if values else "",
            "max": f"{max(values):.6g}" if values else "",
            "note": "; ".join(sorted(group_notes.get(key, set()))),
        }
        for field, expected in expected_stats.items():
            if row.get(field, "") != expected:
                errors.append(
                    f"summary.csv:{line_number}: {field}={row.get(field)!r} expected={expected!r} for {key}"
                )

    for key in sorted(set(groups) - set(summary_groups)):
        errors.append(f"summary.csv missing metric group {key}")
    for key in sorted(set(summary_groups) - set(groups)):
        errors.append(f"summary.csv contains unknown metric group {key}")

    raw_dir = result_dir / "raw"
    if not raw_dir.is_dir():
        errors.append(f"raw is not a directory: {raw_dir}")
    else:
        for (category, target), statuses in sorted(target_statuses.items()):
            if statuses & {"OK", "FAILED"}:
                expected = raw_dir / f"{category}__{target}.log"
                if not expected.is_file():
                    errors.append(f"missing raw log for executed target: {expected}")

    summary_md = result_dir / "summary.md"
    if summary_md.is_file() and not summary_md.read_text(
        encoding="utf-8", errors="replace"
    ).strip():
        errors.append("summary.md is empty")

    if failed_count and not args.allow_failed:
        errors.append(
            f"result contains {failed_count} FAILED metric row(s); use --allow-failed only for intentional failure injection"
        )

    if errors:
        for error in errors:
            print(f"ERROR: {error}", file=sys.stderr)
        print(f"result validation failed with {len(errors)} error(s)", file=sys.stderr)
        return 1

    print(
        f"results valid: directory={result_dir} metrics={len(metrics)} "
        f"groups={len(groups)} failed={failed_count}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
