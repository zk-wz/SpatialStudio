#!/usr/bin/env python3
"""Summarize explicitly captured right-hand recordings without printing joint positions."""
import argparse
from collections import Counter
import json
from pathlib import Path
import tarfile


def entries(path):
    if path.is_dir():
        for item in sorted(path.glob("*.jsonl*")):
            yield item.name, item.read_bytes()
    elif tarfile.is_tarfile(path):
        with tarfile.open(path) as archive:
            for member in archive:
                if member.isfile() and ".jsonl" in member.name:
                    with archive.extractfile(member) as stream:
                        yield member.name, stream.read()
    else:
        yield path.name, path.read_bytes()


def max_gap_ms(rows, field):
    times = sorted({r[field] for r in rows if isinstance(r.get(field), (int, float))})
    return round(max((b - a for a, b in zip(times, times[1:])), default=0) / 1e6, 3)


def value_range(rows, key):
    values = [r[key] for r in rows if isinstance(r.get(key), (int, float))]
    return [round(min(values), 4), round(max(values), 4)] if values else None


def summarize(name, data):
    rows = []
    malformed = 0
    for line in data.splitlines():
        try:
            row = json.loads(line)
            if isinstance(row, dict):
                rows.append(row)
        except (ValueError, UnicodeDecodeError):
            malformed += 1
    header = next((r for r in rows if r.get("kind") == "header"), None)
    if header is None:
        return {"file": name, "complete": False, "error": "missing header", "malformed_lines": malformed}
    raw = [r for r in rows if r.get("kind") == "raw" and r.get("hand") == "RIGHT"]
    frames = [r for r in rows if r.get("kind") == "frame" and r.get("hand") == "RIGHT"]
    valid = [r for r in raw if r.get("palm_valid")]
    consumed = [r for r in frames if r.get("new_sample")]
    joints = [r for r in raw if isinstance(r.get("joints"), list)]
    events = [r for r in rows if r.get("kind") == "gesture" and r.get("hand") == "RIGHT"]
    cue = next((r for r in rows if r.get("kind") == "cue"), None)
    end = next((r for r in reversed(rows) if r.get("kind") == "end"), {})
    complete = bool(end.get("complete")) and not name.endswith(".partial") and malformed == 0
    available = header.get("target_model_available", False)
    shortcuts_enabled = header.get("enabled", True)
    enabled = header.get("recognition_enabled", shortcuts_enabled)
    scored = available and enabled
    paused_frames = sum(r.get("recognition_enabled") is False for r in frames)
    negative = header.get("mode") == "NO_INTENT"
    negative_observed = scored and negative and (not paused_frames or bool(events))
    actual = [r.get("direction") for r in events]
    expected = header.get("expected")
    hints = []
    if not raw:
        hints.append("No SDK callbacks captured.")
    elif not valid:
        hints.append("Callbacks contain no valid right-hand palm.")
    if not available:
        hints.append("Capture only: no model is installed; this record has no recognition or false-trigger score.")
    if not complete:
        observation = "incomplete"
    elif not available:
        observation = "captured; awaiting model"
    elif not enabled:
        observation = "captured; recognition disabled"
    elif paused_frames:
        observation = "captured; recognition coverage partial"
    else:
        observation = "model events recorded"
    return {
        "file": name, "batch": header.get("batch"), "round": header.get("round"), "hand": "RIGHT",
        "schema": header.get("schema"), "protocol": header.get("protocol"), "mode": header.get("mode"),
        "target_model_available": available, "recognition_enabled": enabled, "shortcuts_enabled": shortcuts_enabled,
        "expected": expected, "complete": complete,
        "observation": observation, "recognition_paused_frames": paused_frames,
        "duration_ms": round(end.get("t_ns", 0) / 1e6, 3), "end_reason": end.get("reason"),
        "cue_ms": round(cue["t_ns"] / 1e6, 3) if cue else None,
        "action_duration_ms": round((end.get("t_ns", 0) - cue["t_ns"]) / 1e6, 3) if cue else None,
        "exact_action_result": (actual == [expected]) if scored and complete and not negative and not paused_frames else None,
        "false_trigger_count": len(events) if negative_observed else None,
        "no_intent_result": (not events) if negative_observed and complete else None,
        "detected": actual, "raw_callbacks": len(raw), "palm_samples": len(valid),
        "consumed_samples": len(consumed), "joint_samples": len(joints),
        "joint_count_range": value_range([{"count": len(r["joints"])} for r in joints], "count"),
        "max_callback_gap_ms": max_gap_ms(raw, "sample_ns"), "max_consumed_gap_ms": max_gap_ms(consumed, "sample_ns"),
        "frame_status": dict(Counter(r.get("status", "unknown") for r in frames)),
        "orientation_samples": sum(r.get("orientation_valid") is True for r in raw),
        "palm_tilt_range_degrees": value_range(raw, "palm_tilt_degrees"),
        "sdk_pinch_samples": sum(r.get("pinch_strength") is not None for r in raw),
        "pinch_strength_range": value_range(raw, "pinch_strength"),
        "pinch_separation_ratio_range": value_range(raw, "pinch_separation_ratio"),
        "finger_extension_range": value_range(raw, "finger_extension"),
        "view_position_samples": sum(r.get("new_sample") is True and r.get("hand_view_local") is not None for r in frames),
        "spatial_manipulation_frames": sum(r.get("spatial_manipulation_active") is True for r in frames),
        "malformed_lines": malformed, "hints": hints,
        "limits": "App-clock observations, not optical timing. Missing joints and preparation/return remain in the recording.",
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="Trace archive, directory, or JSONL file")
    parser.add_argument("--batch", help="Batch UUID or displayed prefix")
    parser.add_argument("--rounds", type=int, nargs="+", help="Start-order record numbers")
    args = parser.parse_args()
    result = []
    for name, data in entries(args.source):
        report = summarize(name, data)
        if args.batch and not (report.get("batch") or "").startswith(args.batch):
            continue
        if args.rounds and report.get("round") not in args.rounds:
            continue
        result.append(report)
    result.sort(key=lambda r: (r.get("batch") or "", r.get("round", 0)))
    print(json.dumps(result, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
