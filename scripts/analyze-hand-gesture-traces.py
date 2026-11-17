#!/usr/bin/env python3
"""Read explicitly captured gesture traces without extracting archives or printing raw poses."""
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
    times = sorted(r[field] for r in rows if isinstance(r.get(field), (int, float)))
    return round(max((b - a for a, b in zip(times, times[1:])), default=0) / 1e6, 3)


def summarize(name, data, hand=None):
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
        return {"file": name, "incomplete": True, "error": "missing header", "malformed_lines": malformed}
    vertical = header.get("protocol") == "vertical-capture-v1"
    capture_only = vertical and not header.get("target_model_available", False)
    hand = hand or (header["hand"] if vertical else "RIGHT")
    raw = [r for r in rows if r.get("kind") in ("raw", "hand_raw") and r.get("hand", "RIGHT") == hand]
    frames = [r for r in rows if r.get("kind") in ("frame", "hand_frame") and r.get("hand", "RIGHT") == hand]
    decisions = [r for r in rows if r.get("kind") in ("decision", "hand_decision") and r.get("hand", "RIGHT") == hand]
    gestures = [r for r in rows if r.get("kind") == "gesture"]
    selected = [r for r in gestures if r.get("hand", "RIGHT") == hand]
    end = next((r for r in reversed(rows) if r.get("kind") == "end"), {})
    valid = [r for r in raw if r.get("palm_valid")]
    consumed = [r for r in frames if r.get("new_sample") and r.get("viewer_right") is not None]
    ages = [(r["t_ns"] + header["started_ns"] - r["sample_ns"]) / 1e6
            for r in consumed if isinstance(r.get("sample_ns"), int)]
    candidate_counts = Counter()
    for row in decisions:
        candidate_counts.update(row.get("candidate_rejections", {}))
    expected = end.get("expected", header.get("expected"))
    actual = [r.get("direction") for r in selected]
    cue = next((r for r in rows if r.get("kind") == "cue"), None)
    action_events = [r.get("direction") for r in selected
                     if cue and cue["t_ns"] <= r["t_ns"] <= end.get("t_ns", 0)]
    complete = bool(end.get("complete")) and not name.endswith(".partial") and malformed == 0
    no_intent = header.get("protocol") == "no-intent-v1"
    reasons = Counter(r.get("reason", "unknown") for r in decisions)
    # Observation only: label-click movement is included; this does not prove the intended stroke hit.
    observation = "incomplete" if not complete else (
        "no event" if not actual else "expected direction observed" if expected in actual else "other direction observed")
    if no_intent:
        observation = "false triggers observed" if gestures else "no false trigger observed"
    elif capture_only:
        observation = "vertical sample captured; no vertical model score" if complete else "incomplete vertical sample"
    hints = []
    if not raw:
        hints.append("No SDK callbacks were captured; inspect frame availability before tuning thresholds.")
    elif not valid:
        hints.append("Callbacks arrived without a selected-hand palm pose.")
    if reasons.get("no_fresh_sample"):
        hints.append("Frames had no fresh usable sample; correlate with raw callback gaps and tracking state.")
    if reasons.get("waiting_rearm"):
        hints.append("The recognizer was waiting for the previous motion to finish during part of this trace.")
    if reasons.get("waiting_return"):
        hints.append("A committed outbound/return leg was suppressed; inspect the trajectory and rearm reasons.")
    if reasons.get("palm_not_upright"):
        hints.append("Part of the trace had a flat or insufficiently upright palm; those positions cannot form candidates.")
    if reasons.get("orientation_unknown"):
        hints.append("Palm-plane orientation was unavailable; inspect the three joint points and orientation_valid.")
    if reasons.get("pinch_manipulation"):
        hints.append("Pinching motion was excluded; correlate SDK strength, fingertip separation and manipulation context.")
    if complete and not actual and valid and not no_intent and not capture_only:
        hints.append("Palm data exists but no event: inspect decision reasons and candidate metrics over time.")
    if capture_only:
        hints.insert(0, "Capture only: decisions/events belong to the horizontal classifier, not a vertical model.")
    return {
        "file": name, "batch": header["batch"], "round": header["round"], "hand": header.get("hand"),
        "selected_hand": hand,
        "all_detected": [{"hand": r.get("hand", "RIGHT"), "direction": r.get("direction")} for r in gestures],
        "schema": header.get("schema", 1), "algorithm": header.get("algorithm"),
        "protocol": header.get("protocol"),
        "purpose": header.get("purpose"),
        "target_model_available": header.get("target_model_available", True),
        "joint_samples": sum(isinstance(r.get("joints"), list) for r in raw),
        "joint_count_range": value_range(
            [{"count": len(r["joints"])} for r in raw if isinstance(r.get("joints"), list)], "count"),
        "horizontal_false_trigger_count": sum(r.get("direction") in ("LEFT", "RIGHT") for r in selected) if vertical else None,
        "horizontal_false_triggers": [{"at_ms": round(r["t_ns"] / 1e6, 3), "direction": r.get("direction"),
            "phase": r.get("trial_phase")} for r in selected if r.get("direction") in ("LEFT", "RIGHT")] if vertical else None,
        "false_trigger_count": len(gestures) if no_intent else None,
        "false_triggers": [{"at_ms": round(r["t_ns"] / 1e6, 3), "hand": r.get("hand", "RIGHT"), "direction": r.get("direction")}
                           for r in gestures] if no_intent else None,
        "no_intent_result": (not gestures) if no_intent and complete else None,
        "cue_ms": round(cue["t_ns"] / 1e6, 3) if cue else None,
        "action_duration_ms": round((end.get("t_ns", 0) - cue["t_ns"]) / 1e6, 3) if cue else None,
        "action_detected": action_events if cue else None,
        "preparation_detected": [r.get("direction") for r in selected if cue and r["t_ns"] < cue["t_ns"]] if cue else None,
        "exact_action_result": (action_events == [expected])
            if not capture_only and cue and complete and header.get("hand", "RIGHT") == hand else None,
        "expected": expected, "detected": actual, "observation": observation, "complete": complete,
        "end_reason": end.get("reason"), "duration_ms": round(end.get("t_ns", 0) / 1e6, 3),
        "raw_callbacks": len(raw), "palm_samples": len(valid), "consumed_samples": len(consumed),
        "first_palm_ms": round(valid[0]["t_ns"] / 1e6, 3) if valid else None,
        "max_callback_gap_ms": max_gap_ms(raw, "sample_ns"),
        "max_consumed_gap_ms": max_gap_ms(consumed, "sample_ns"),
        "max_arrival_to_frame_ms": round(max(ages, default=0), 3),
        "frame_status": dict(Counter(r.get("status", "unknown") for r in frames)),
        "decision_reasons": dict(reasons), "candidate_results": dict(candidate_counts),
        "orientation_recorded": any("orientation_valid" in r for r in raw),
        "orientation_samples": sum(r.get("orientation_valid") is True for r in raw),
        "pinch_features_recorded": any("pinch_strength" in r for r in raw),
        "sdk_pinch_samples": sum(r.get("pinch_strength") is not None for r in raw),
        "tip_separation_samples": sum(r.get("pinch_separation_ratio") is not None for r in raw),
        "pinch_strength_range": value_range(raw, "pinch_strength"),
        "pinch_separation_ratio_range": value_range(raw, "pinch_separation_ratio"),
        "finger_extension_samples": sum(r.get("finger_extension") is not None for r in raw),
        "finger_extension_range": value_range(raw, "finger_extension"),
        "view_required": header.get("view_required", False),
        "view_policy": header.get("view_policy", "full_path_central" if header.get("view_required") else "legacy_motion_only"),
        "view_position_recorded": any("hand_view_local" in r for r in frames),
        "view_position_samples": sum(r.get("new_sample") is True and r.get("hand_view_local") is not None for r in frames),
        "outside_view_samples": sum(r.get("new_sample") is True and r.get("inside_gesture_view") is False for r in frames),
        "outside_stroke_view_samples": sum(r.get("new_sample") is True and r.get("inside_gesture_stroke_view") is False for r in frames),
        "horizontal_view_recorded": any("inside_horizontal_gesture_view" in r for r in frames),
        "outside_horizontal_view_samples": sum(r.get("new_sample") is True and r.get("inside_horizontal_gesture_view") is False for r in frames),
        "outside_horizontal_stroke_view_samples": sum(r.get("new_sample") is True and r.get("inside_horizontal_gesture_stroke_view") is False for r in frames),
        "pinch_sources": dict(Counter(r.get("state", {}).get("pinch_source", "unavailable") for r in decisions)),
        "spatial_manipulation_frames": sum(r.get("spatial_manipulation_active") is True for r in frames),
        "match_kinds": dict(Counter(r["match_kind"] for r in decisions if r.get("match_kind"))),
        "palm_tilt_range_degrees": tilt_range(raw),
        "motion_phases": dict(Counter(r.get("state", {}).get("phase", "unknown") for r in decisions)),
        "rearm_reasons": dict(Counter(r["rearm_reason"] for r in decisions if r.get("rearm_reason"))),
        "malformed_lines": malformed, "hints": hints,
        "limits": "App-clock observations; not camera-to-SDK latency. Start/end button movements remain in the trace.",
    }


def tilt_range(rows):
    values = [r["palm_tilt_degrees"] for r in rows
              if r.get("orientation_valid") and isinstance(r.get("palm_tilt_degrees"), (int, float))]
    return [round(min(values), 2), round(max(values), 2)] if values else None


def value_range(rows, key):
    values = [r[key] for r in rows if isinstance(r.get(key), (int, float))]
    return [round(min(values), 4), round(max(values), 4)] if values else None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="Trace archive, directory, or JSONL file")
    parser.add_argument("--batch", help="Batch UUID or its displayed prefix")
    parser.add_argument("--rounds", type=int, nargs="+", help="Start-order record numbers")
    parser.add_argument("--hand", choices=("RIGHT", "LEFT"),
                        help="Defaults to the target hand for vertical capture, otherwise RIGHT; normal-use false-trigger totals include both hands")
    args = parser.parse_args()
    result = []
    for name, data in entries(args.source):
        report = summarize(name, data, args.hand)
        if args.batch and not report.get("batch", "").startswith(args.batch):
            continue
        if args.rounds and report.get("round") not in args.rounds:
            continue
        result.append(report)
    result.sort(key=lambda r: (r.get("batch", ""), r.get("round", 0)))
    print(json.dumps(result, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
