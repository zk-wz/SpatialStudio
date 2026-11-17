#!/usr/bin/env python3
"""Replay captured frames through the compiled production recognizer; no device or pose output."""
import argparse
import json
import os
from pathlib import Path
import runpy
import subprocess
from itertools import product


RUNNER = r"""
import java.io.*;
import com.zkwz.spatialstudio.windowhost.*;
public final class GestureReplay {
    public static void main(String[] args) throws Exception {
        if (args[0].equals("defaults")) {
            HandSwipeModel m = new HandSwipeModel();
            System.out.println("{\"travel_m\":" + m.getTravelM() + ",\"direction_ratio\":" + m.getDirectionRatio()
                + ",\"upright_enter_degrees\":" + m.getUprightEnterDegrees() + ",\"upright_exit_degrees\":"
                + m.getUprightExitDegrees() + ",\"straightness\":" + m.getStraightness()
                + ",\"short_travel_m\":" + m.getShortTravelM() + ",\"short_speed_mps\":" + m.getShortSpeedMps() + ",\"model_id\":\"" + HandSwipeModel.ID + "\",\"vertical_defaults\":["
                + m.getVerticalTravelM() + "," + m.getVerticalSpeedMps() + "," + m.getVerticalTiltDegrees() + ","
                + m.getVerticalDirectionRatio() + "," + m.getVerticalReleaseStrength() + ","
                + m.getDownTravelM() + "," + m.getDownSpeedMps() + "," + m.getDownTiltDegrees() + ","
                + m.getShortUpTravelM() + "," + m.getShortUpSpeedMps() + "]}");
            return;
        }
        HandSwipeModel defaults = new HandSwipeModel();
        HandSwipeModel configured = args.length == 22 ? new HandSwipeModel(
                Float.parseFloat(args[0]), Float.parseFloat(args[1]), Float.parseFloat(args[2]), Float.parseFloat(args[3]), Float.parseFloat(args[4]),
                Float.parseFloat(args[5]), Float.parseFloat(args[6]), Float.parseFloat(args[7]), Float.parseFloat(args[8]), Float.parseFloat(args[9]),
                Float.parseFloat(args[10]), Float.parseFloat(args[11]), Float.parseFloat(args[12]), Float.parseFloat(args[13]), Float.parseFloat(args[14]),
                Float.parseFloat(args[15]), Float.parseFloat(args[16]), Float.parseFloat(args[17]), Float.parseFloat(args[18]), Float.parseFloat(args[19]),
                Float.parseFloat(args[20]), Float.parseFloat(args[21])) :
            new HandSwipeModel(Float.parseFloat(args[0]), Float.parseFloat(args[1]), Float.parseFloat(args[2]),
                Float.parseFloat(args[3]), Float.parseFloat(args[4]), Float.parseFloat(args[5]), Float.parseFloat(args[6]),
                defaults.getShortDirectionRatio(), defaults.getPinchEnterStrength(), defaults.getPinchExitStrength(),
                defaults.getPinchCloseRatio(), defaults.getPinchOpenRatio(), defaults.getVerticalTravelM(),
                defaults.getVerticalSpeedMps(), defaults.getVerticalTiltDegrees(), defaults.getVerticalDirectionRatio(),
                defaults.getVerticalReleaseStrength(), defaults.getDownTravelM(), defaults.getDownSpeedMps(), defaults.getDownTiltDegrees(),
                defaults.getShortUpTravelM(), defaults.getShortUpSpeedMps());
        HandSwipeRecognizer model = new HandSwipeRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS, configured, true, GestureHand.RIGHT);
        BufferedReader input = new BufferedReader(new InputStreamReader(System.in));
        String line;
        while ((line = input.readLine()) != null) {
            String[] p = line.split("\\t");
            if (p[0].equals("record")) {
                model = new HandSwipeRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS, configured, Boolean.parseBoolean(p[1]), GestureHand.valueOf(p[2]));
                continue;
            }
            if (p[0].equals("reset")) { model.reset(); continue; }
            HandMotionPoint point = new HandMotionPoint(Float.parseFloat(p[4]), Float.parseFloat(p[5]), Float.parseFloat(p[6]));
            HandMotionPoint axis = new HandMotionPoint(Float.parseFloat(p[7]), 0f, Float.parseFloat(p[8]));
            Float tilt = p[9].equals("unknown") ? null : Float.valueOf(p[9]);
            Float pinchStrength = p[10].equals("unknown") ? null : Float.valueOf(p[10]);
            Float separation = p[11].equals("unknown") ? null : Float.valueOf(p[11]);
            Float extension = p[12].equals("unknown") ? null : Float.valueOf(p[12]);
            if (extension == null && p.length > 13) {
                java.util.List<HandMotionPoint> fingers = new java.util.ArrayList<>();
                for (int i = 13; i < 49; i += 3) fingers.add(p[i].equals("unknown") ? null :
                    new HandMotionPoint(Float.parseFloat(p[i]), Float.parseFloat(p[i+1]), Float.parseFloat(p[i+2])));
                extension = HandFingerShape.INSTANCE.extension(fingers);
            }
            HandMotionPoint view = p[49].equals("unknown") ? null :
                new HandMotionPoint(Float.parseFloat(p[49]), Float.parseFloat(p[50]), Float.parseFloat(p[51]));
            final java.util.concurrent.atomic.AtomicReference<java.util.Map<String, ? extends Object>> decision = new java.util.concurrent.atomic.AtomicReference<>();
            GestureDirection direction = model.accept(point, Long.parseLong(p[3]), axis,
                value -> { decision.set(value); return kotlin.Unit.INSTANCE; }, tilt, new HandPinchEvidence(pinchStrength, separation, extension), view);
            if (direction != null) {
                java.util.Map<String, ? extends Object> d = decision.get();
                System.out.println(p[1] + "\t" + p[2] + "\t" + direction.name() + "\t" + d.get("horizontal_m")
                    + "," + d.get("vertical_m") + "," + d.get("depth_m") + "," + d.get("path_m") + "," + d.get("candidate_duration_ns"));
            }
        }
    }
}
"""


def load_records(source, rounds, batch):
    entries = runpy.run_path(str(Path(__file__).with_name("analyze-hand-gesture-traces.py")))["entries"]
    records = []
    for name, data in entries(source):
        rows = []
        for line in data.splitlines():
            try:
                row = json.loads(line)
                if isinstance(row, dict):
                    rows.append(row)
            except (ValueError, UnicodeDecodeError):
                pass
        header = next((r for r in rows if r.get("kind") == "header"), None)
        if not header or (rounds and header["round"] not in rounds):
            continue
        if batch and not header["batch"].startswith(batch):
            continue
        end = next((r for r in reversed(rows) if r.get("kind") == "end"), {})
        cue = next((r for r in rows if r.get("kind") == "cue"), None)
        records.append({"file": name, "header": header, "end": end, "cue": cue, "rows": rows})
    return sorted(records, key=lambda r: (r["header"]["batch"], r["header"]["round"]))


def replay_input(records, trajectory_only, hand="RIGHT"):
    lines = []
    for index, record in enumerate(records):
        lines.append("record\t" + str(record["header"].get("view_required", False)).lower() + "\t" + hand)
        # Only the exact original SDK sample can supply missing shape evidence in older traces.
        raw = {(r.get("hand", "RIGHT"), r.get("sample_ns")): r for r in record["rows"] if r.get("kind") == "raw"}
        for row in record["rows"]:
            if row.get("kind") not in ("frame", "hand_frame") or row.get("hand", "RIGHT") != hand:
                continue
            if row.get("enabled") is False or row.get("palm") is None or row.get("viewer_right") is None:
                lines.append("reset")
                continue
            if not row.get("new_sample"):
                continue
            x, y, z = row["palm"]
            rx, _, rz = row["viewer_right"]
            tilt = 90 if trajectory_only else row.get("palm_tilt_degrees")
            strength = row.get("pinch_strength")
            separation = row.get("pinch_separation_ratio")
            extension = row.get("finger_extension")
            joints = {j["index"]: j.get("position") for j in raw.get((hand, row["sample_ns"]), {}).get("joints", [])}
            fingers = [joints.get(f"{finger}_{bone}") for finger in ("MIDDLE", "RING", "LITTLE")
                       for bone in ("PROXIMAL", "INTERMEDIATE", "DISTAL", "TIP")]
            shape = [v if v is not None else "unknown" for p in fingers for v in (p or [None, None, None])]
            view = row.get("hand_view_local") or ["unknown", "unknown", "unknown"]
            lines.append("\t".join(map(str, ["sample", index, row["t_ns"], row["sample_ns"], x, y, z,
                                             rx, rz, "unknown" if tilt is None else tilt,
                                             "unknown" if strength is None else strength,
                                             "unknown" if separation is None else separation,
                                             "unknown" if extension is None else extension, *shape, *view])))
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("--batch")
    parser.add_argument("--rounds", type=int, nargs="+")
    parser.add_argument("--ratios", type=float, nargs="+")
    parser.add_argument("--travels", type=float, nargs="+")
    parser.add_argument("--enters", type=float, nargs="+")
    parser.add_argument("--exits", type=float, nargs="+")
    parser.add_argument("--straightness", type=float, nargs="+")
    parser.add_argument("--short-travels", type=float, nargs="+")
    parser.add_argument("--short-speeds", type=float, nargs="+")
    parser.add_argument("--model-file", type=Path, help="Full model array or JSON object with model; overrides the candidate grid")
    parser.add_argument("--trajectory-only", action="store_true",
                        help="Explicitly bypass posture for component analysis; never validates the upright-palm model")
    parser.add_argument("--hand", choices=("RIGHT", "LEFT"), default="RIGHT")
    args = parser.parse_args()
    root = Path(__file__).resolve().parent.parent
    classes = root / "SpatialStudio/spatial-window-host/build/tmp/kotlin-classes/debug"
    cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1"
    stdlib = sorted((cache / "org.jetbrains.kotlin/kotlin-stdlib").glob("*/*/kotlin-stdlib-*.jar"))[-1]
    work = root / "tmp/hand-gesture-replay"
    work.mkdir(parents=True, exist_ok=True)
    source = work / "GestureReplay.java"
    source.write_text(RUNNER)
    classpath = os.pathsep.join(map(str, [classes, stdlib, work]))
    subprocess.run(["javac", "-cp", classpath, "-d", str(work), str(source)], check=True, capture_output=True, text=True)
    defaults = json.loads(subprocess.run(["java", "-cp", classpath, "GestureReplay", "defaults"],
                                        check=True, capture_output=True, text=True).stdout)
    records = load_records(args.source, args.rounds, args.batch)
    data = replay_input(records, args.trajectory_only, args.hand)
    results = []
    choices = product(args.travels or [defaults["travel_m"]], args.ratios or [defaults["direction_ratio"]],
                      args.enters or [defaults["upright_enter_degrees"]], args.exits or [defaults["upright_exit_degrees"]],
                      args.straightness or [defaults["straightness"]], args.short_travels or [defaults["short_travel_m"]],
                      args.short_speeds or [defaults["short_speed_mps"]])
    full_model = None
    if args.model_file:
        saved = json.loads(args.model_file.read_text())
        full_model = saved["model"] if isinstance(saved, dict) else saved
        # Earlier model arrays have the original 12 horizontal values. Vertical defaults are versioned in Kotlin.
        if len(full_model) in (12, 17, 19, 20):
            full_model = full_model + defaults["vertical_defaults"][len(full_model) - 12:]
        choices = [full_model[:7]]
    for travel, ratio, enter, exit_angle, straightness, short_travel, short_speed in choices:
        model_args = list(map(str, full_model)) if full_model is not None else list(map(str,
            [travel, ratio, enter, exit_angle, straightness, short_travel, short_speed]))
        run = subprocess.run(["java", "-cp", classpath, "GestureReplay", *model_args],
                             input=data, check=True, capture_output=True, text=True)
        events = {i: [] for i in range(len(records))}
        for line in run.stdout.splitlines():
            index, at, direction, metrics = line.split("\t")
            h, y, z, path, duration = map(float, metrics.split(","))
            events[int(index)].append({"at_ns": int(at), "direction": direction,
                "candidate": {"horizontal_m": h, "vertical_m": y, "depth_m": z, "path_m": path, "duration_ms": duration / 1e6}})
        summaries = []
        for i, record in enumerate(records):
            header, end, cue = record["header"], record["end"], record["cue"]
            selected_rows = [r for r in record["rows"] if r.get("hand", "RIGHT") == args.hand]
            actual = events[i]
            scored = [e for e in actual if cue and cue["t_ns"] <= e["at_ns"] <= end.get("t_ns", 0)]
            summaries.append({
                "batch": header["batch"], "round": header["round"], "expected": end.get("expected"),
                "protocol": header.get("protocol"), "target_hand": header.get("hand"),
                "target_model_available": header.get("target_model_available", True),
                "replay_scope": "full_view_and_motion" if header.get("view_required") else "legacy_motion_only",
                "view_filter_evaluable": bool(header.get("view_required")),
                "view_sample_count": sum(r.get("kind") in ("frame", "hand_frame") and r.get("new_sample") is True and
                    r.get("hand_view_local") is not None for r in selected_rows),
                "full_system_trial_result": ([e["direction"] for e in actual] == [end.get("expected")] and len(scored) == 1)
                    if header.get("view_required") and cue and end.get("complete") and header.get("hand", "RIGHT") == args.hand else None,
                "horizontal_cross_direction_events": sum(e["direction"] in ("LEFT", "RIGHT") for e in actual)
                    if header.get("protocol") == "vertical-capture-v1" else None,
                "orientation_recorded": any("palm_tilt_degrees" in r for r in selected_rows),
                "pinch_features_recorded": any("pinch_strength" in r for r in selected_rows),
                "pinch_feature_samples": sum(r.get("kind") in ("frame", "hand_frame") and r.get("new_sample") and
                    (r.get("pinch_strength") is not None or r.get("pinch_separation_ratio") is not None) for r in selected_rows),
                "initial_history_unavailable": not header.get("recognizer_reset", False),
                "events": [{"at_s": round(e["at_ns"] / 1e9, 3), "direction": e["direction"], "candidate": e["candidate"]} for e in actual],
                "cue_window_directions": [e["direction"] for e in scored] if cue else None,
                "exact_trial_result": ([e["direction"] for e in actual] == [end.get("expected")] and len(scored) == 1)
                if cue and end.get("complete") and header.get("hand", "RIGHT") == args.hand else None,
                "exact_cue_result": ([e["direction"] for e in scored] == [end.get("expected")])
                if cue and end.get("complete") and header.get("hand", "RIGHT") == args.hand else None,
                "false_trigger_count": len(actual) if header.get("protocol") == "no-intent-v1" else None,
                "no_intent_result": not actual if header.get("protocol") == "no-intent-v1" and end.get("complete") else None,
            })
        results.append({"travel_m": travel, "direction_ratio": ratio, "upright_enter_degrees": enter,
                        "upright_exit_degrees": exit_angle, "straightness": straightness,
                        "short_travel_m": short_travel, "short_speed_mps": short_speed, "records": summaries})
    print(json.dumps({"trajectory_only": args.trajectory_only, "hand": args.hand,
        "replay_model_id": defaults["model_id"], "full_model": full_model,
        "limits": "Production recognizer replay from recorded consumption frames. Posture bypass is diagnostic only; "
                  "older traces lack orientation, pinch features, initial history or cue timing. Missing pinch features cannot validate "
                  "the manipulation filter. Replay uses the selected candidate parameters, not recorded per-hand parameter changes. "
                  "No-intent results cover only the selected hand. The current four-direction core can score old vertical "
                  "capture for legacy motion only when view_required is absent; no head-relative position is fabricated. Legacy exact_trial_result/no_intent_result cannot validate the central-view filter. New captures require view evidence even when all of it is missing. Original online events/metadata remain unchanged; no accuracy claim for unlabeled events.",
        "results": results}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
