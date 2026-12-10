#!/usr/bin/env python3
"""Train and verify the right-hand gesture model using production Kotlin features and sequence decisions."""
import argparse
import gzip
import json
import os
from pathlib import Path
import runpy
import struct
import tarfile
import subprocess
import numpy as np
import sklearn
from sklearn.ensemble import ExtraTreesClassifier
from sklearn.model_selection import StratifiedKFold

EXPORT = 'import java.util.*;import java.nio.file.*;import org.json.*;import com.zkwz.spatialstudio.windowhost.*;\npublic class ExportRightFeatures {public static void main(String[] args)throws Exception{\n JSONObject input=new JSONObject(Files.readString(Path.of(args[0])));JSONArray output=new JSONArray();\n for(Object value:input.getJSONArray("cases")){JSONObject row=(JSONObject)value;JSONObject copy=new JSONObject(row.toString());if(copy.isNull("direction"))copy.put("direction","LEFT");GestureRecordedCase c=GestureProfileCodec.INSTANCE.readCase(copy);\n RightGestureFeatures extractor=new RightGestureFeatures();JSONArray candidates=new JSONArray();\n for(GestureMotionFrame f:c.getFrames())for(RightGestureCandidate p:extractor.accept(f)){JSONArray x=new JSONArray();for(float v:p.getFeatures())x.put(v);candidates.put(new JSONObject().put("at",f.getObservedNs()).put("sample",f.getSampleNs()).put("start",p.getStarted()).put("direction",p.getDirection()).put("x",x));}\n output.put(new JSONObject().put("id",c.getId()).put("expected",row.get("direction")).put("cue",c.getCueNs()).put("end",c.getEndNs()).put("candidates",candidates));\n }Files.writeString(Path.of(args[1]),new JSONObject().put("names",RightGestureFeatures.Companion.getNAMES()).put("cases",output).toString());System.out.println("exported "+output.length()+" complete trajectories");}}\n'

REPLAY = 'import java.util.*;import java.nio.file.*;import org.json.*;import com.zkwz.spatialstudio.windowhost.*;\npublic class ReplayRight {public static void main(String[] args)throws Exception{\n JSONObject corpus=new JSONObject(Files.readString(Path.of(args[0])));RightGestureWeights classifier=RightGestureWeights.Companion.read(Files.newInputStream(Path.of(args[1])));\n List<JSONObject> cases=new ArrayList<>();List<List<RightGestureTick>> ticks=new ArrayList<>();\n for(Object x:corpus.getJSONArray("cases")){JSONObject row=(JSONObject)x;JSONObject copy=new JSONObject(row.toString());if(copy.isNull("direction"))copy.put("direction","LEFT");GestureRecordedCase c=GestureProfileCodec.INSTANCE.readCase(copy);\n cases.add(row);ticks.add(RightHandGestureRecognizer.Companion.prepare(c.getFrames(),classifier));}\n JSONArray grid=new JSONArray();for(float confidence:new float[]{.72f,.78f,.82f,.86f,.88f,.9f,.92f,.94f,.96f})for(float travel:new float[]{.04f,.06f,.08f})for(long delay:new long[]{20,40,60,80,100}){\n RightGestureParameters parameters=new RightGestureParameters(confidence,travel,delay,.65f);JSONArray rows=new JSONArray();int matches=0,wrong=0,fp=0;\n for(int i=0;i<cases.size();i++){JSONObject c=cases.get(i);RightGestureSequence seq=new RightGestureSequence(parameters);JSONArray events=new JSONArray();int correct=0;\n for(RightGestureTick tick:ticks.get(i)){GestureDirection d=seq.accept(tick);if(d!=null){long at=tick.getFrame().getObservedNs();events.put(new JSONObject().put("at",at).put("direction",d.name()));if(d.name().equals(c.optString("direction"))&&at>=c.getLong("cue_ns")&&at<=c.getLong("end_ns"))correct++;}}\n boolean negative=c.isNull("direction");boolean matched=!negative&&events.length()==1&&correct==1;if(matched)matches++;if(negative)fp+=events.length();else wrong+=events.length()-correct+Math.max(0,events.length()-1);\n rows.put(new JSONObject().put("id",c.get("id")).put("expected",c.get("direction")).put("matched",matched).put("events",events));}\n grid.put(new JSONObject().put("confidence",confidence).put("travel",travel).put("delay",delay).put("matches",matches).put("wrong",wrong).put("fp",fp).put("rows",rows));\n }Files.writeString(Path.of(args[2]),grid.toString());}}\n'


def extract(archives, exclusions):
    read = runpy.run_path(
        str(Path(__file__).with_name("analyze-hand-gesture-traces.py"))
    )["entries"]
    cases = {}
    for archive in archives:
        for name, data in read(archive):
            rows = [json.loads(line) for line in data.splitlines()]
            header = next((r for r in rows if r.get("kind") == "header"), None)
            end = next((r for r in rows if r.get("kind") == "end"), None)
            if (
                not header
                or not end
                or not end.get("complete")
                or name.endswith(".partial")
            ):
                continue
            identifier = header["batch"][:8] + "-" + str(header["round"])
            if identifier in exclusions:
                continue
            cue = next((r for r in rows if r.get("kind") == "cue"), None)
            raw = {r["sample_ns"]: r for r in rows if r.get("kind") == "raw"}
            frames = []
            for row in rows:
                if row.get("kind") != "frame":
                    continue
                stamp = row.get("sample_ns")
                missing = (
                    row.get("palm") is None
                    or row.get("viewer_right") is None
                    or stamp is None
                )
                if not missing and not row.get("new_sample"):
                    continue
                frames.append(
                    [
                        row["t_ns"],
                        stamp - header["started_ns"] if stamp else row["t_ns"],
                        row.get("palm"),
                        row.get("viewer_right"),
                        row.get("palm_tilt_degrees"),
                        row.get("pinch_strength"),
                        row.get("pinch_separation_ratio"),
                        row.get("finger_extension"),
                        row.get("hand_view_local"),
                        raw.get(stamp, {}).get("joints"),
                        row.get("spatial_manipulation_active", False),
                    ]
                )
            cases[identifier] = dict(
                id=identifier,
                direction=header["expected"] if header["mode"] == "GUIDED" else None,
                cue_ns=cue["t_ns"] if cue else 0,
                end_ns=end["t_ns"],
                frames=frames,
                mode=header["mode"],
            )
    return sorted(
        cases.values(),
        key=lambda c: (c["id"].rsplit("-", 1)[0], int(c["id"].rsplit("-", 1)[1])),
    )


def extract_profiles(archives):
    """Read legacy groups and individually compressed recordings from the active epochs."""
    directions = {"LEFT", "RIGHT", "UP", "DOWN"}
    cases = {}
    for archive in archives:
        with tarfile.open(archive) as stream:
            members = {Path(member.name): member for member in stream if member.isfile()}
            epochs = {}
            for path, member in members.items():
                if path.suffix == ".json" and path.stem in directions:
                    with stream.extractfile(member) as group_file:
                        group = json.load(group_file)
                    epochs[path] = group.get("epoch", 0)
                    for case in group.get("cases", ()):
                        cases[case["id"]] = case
            for path, member in members.items():
                if path.parent.name not in directions or not path.name.endswith(".json.gz"):
                    continue
                epoch = epochs.get(path.parent.with_suffix(".json"), 0)
                if not path.name.startswith(f"{epoch}-"):
                    continue
                with stream.extractfile(member) as case_file, gzip.GzipFile(fileobj=case_file) as decoded:
                    case = json.load(decoded)
                    cases[case["id"]] = case
    return sorted(cases.values(), key=lambda case: case["id"])


def training_rows(data):
    names = data["names"]
    records = data["cases"]
    last_ext = names.index("extension_last")
    min_ext = names.index("extension_prior_min")
    rows = []
    labels = []
    weights = []
    groups = []
    for rid, case in enumerate(records):
        candidates = case["candidates"]
        valid = [
            r
            for r in candidates
            if case["expected"]
            and case["cue"] <= r["at"] <= case["end"]
            and r["direction"] == case["expected"]
            and r["x"][last_ext] >= 0.8
            and r["x"][min_ext] < 0.8
        ]
        peak = max(valid, key=lambda r: r["x"][0]) if valid else None
        local = []
        for row in candidates:
            positive = bool(
                peak
                and case["cue"] <= row["at"] <= min(case["end"], peak["at"] + 250e6)
                and row["direction"] == case["expected"]
                and row["x"][0] >= peak["x"][0] * 0.45
                and row["x"][last_ext] >= 0.78
            )
            negative = (
                not case["expected"]
                or row["at"] < case["cue"]
                or row["direction"] != case["expected"]
                or peak
                and row["at"] > peak["at"] + 450e6
                or row["x"][last_ext] < 0.7
            )
            if positive or negative:
                local.append((row, int(positive)))
        counts = {v: sum(y == v for r, y in local) for v in (0, 1)}
        for row, label in local:
            rows.append(row["x"])
            labels.append(label)
            weights.append(1 / counts[label])
            groups.append(rid)
    return (
        np.array(rows, dtype=np.float32),
        np.array(labels),
        np.array(weights),
        np.array(groups),
    )


def augment(X, y, weights, groups, names):
    rng = np.random.RandomState(1811)
    variants = [X]
    for _ in range(3):
        values = X.copy()
        scale = rng.uniform(0.9, 1.1, (len(X), 1))
        time = rng.uniform(0.85, 1.15, (len(X), 1))
        values[:, [0, 1, 2, 4, 5]] *= scale
        values[:, 3:4] *= time
        values[:, [4, 5, names.index("end_speed")]] /= time
        for i, name in enumerate(names):
            if any(
                name.startswith(k + "_") or name.endswith("_" + k)
                for k in (
                    "tilt",
                    "pinch",
                    "extension",
                    "index",
                    "middle",
                    "ring",
                    "little",
                )
            ) and not any(part in name for part in ("age", "delta")):
                present = values[:, i] >= 0
                values[present, i] += rng.normal(0, 0.02, int(present.sum()))
        first = names.index("view_first_x")
        last = names.index("view_last_x")
        present = values[:, first] != -100
        shift = rng.normal(0, 0.025, (int(present.sum()), 3))
        values[present, first : first + 3] += shift
        values[present, last : last + 3] += shift
        variants.append(values)
    return (
        np.concatenate(variants),
        np.tile(y, 4),
        np.tile(weights, 4) / 4,
        np.tile(groups, 4),
    )


def export_model(classifier, identifier, names, path):
    trees = []
    for estimator in classifier.estimators_:
        t = estimator.tree_
        p = t.value[:, 0, 1] / t.value[:, 0, :].sum(axis=1)
        trees.append(
            dict(
                feature=t.feature.tolist(),
                threshold=t.threshold.tolist(),
                left=t.children_left.tolist(),
                right=t.children_right.tolist(),
                probability=p.tolist(),
            )
        )
    model = dict(id=identifier, features=names, trees=trees)
    path.write_text(json.dumps(model, separators=(",", ":")))
    return model


def binary(model, path):
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("wb") as stream:
        identifier = model["id"].encode()
        stream.write(struct.pack(">i", len(identifier)))
        stream.write(identifier)
        stream.write(struct.pack(">i", len(model["trees"])))
        for tree in model["trees"]:
            n = len(tree["feature"])
            stream.write(struct.pack(">i", n))
            for key, code in [
                ("feature", "i"),
                ("threshold", "d"),
                ("left", "i"),
                ("right", "i"),
                ("probability", "f"),
            ]:
                stream.write(struct.pack(">" + str(n) + code, *tree[key]))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--traces", type=Path, nargs="+", required=True)
    parser.add_argument(
        "--profiles", type=Path, nargs="+", default=[],
        help="Archives of personal right-hand recordings",
    )
    parser.add_argument(
        "--exclude-id",
        nargs="*",
        default=[],
        help="Explicitly reviewed label conflicts; never inferred from fitting failures",
    )
    parser.add_argument("--work", type=Path, default=Path("tmp/right-hand-training"))
    parser.add_argument(
        "--classes",
        type=Path,
        default=Path(
            "SpatialStudio/spatial-window-host/build/tmp/kotlin-classes/debug"
        ),
    )
    parser.add_argument("--model-id", required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--metadata", type=Path, required=True)
    parser.add_argument("--golden", type=Path)
    parser.add_argument("--folds", type=int, default=4)
    parser.add_argument(
        "--reference-weight", type=float, default=1.0,
        help="Relative weight of trace records, including no-intent sessions",
    )
    args = parser.parse_args()
    work = args.work
    work.mkdir(parents=True, exist_ok=True)
    cache = (
        Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
        / "caches/modules-2/files-2.1"
    )
    deps = [
        sorted((cache / group).glob(version + "/*/*.jar"))[-1]
        for group, version in [
            ("org.jetbrains.kotlin/kotlin-stdlib", "2.2.0"),
            ("org.json/json", "*"),
        ]
    ]
    cp = os.pathsep.join(map(str, [work, args.classes, *deps]))
    for name, source in [("ExportRightFeatures", EXPORT), ("ReplayRight", REPLAY)]:
        file = work / (name + ".java")
        file.write_text(source)
        subprocess.run(["javac", "-cp", cp, "-d", str(work), str(file)], check=True)
    exclusions = set(args.exclude_id)
    trace_cases = extract(args.traces, exclusions)
    trace_ids = {case["id"] for case in trace_cases}
    personal_cases = [
        case for case in extract_profiles(args.profiles)
        if case["id"] not in exclusions and case["id"] not in trace_ids
    ]
    cases = trace_cases + personal_cases
    corpus = work / "corpus.json"
    corpus.write_text(json.dumps({"cases": cases}))
    feature_file = work / "features.json"
    subprocess.run(
        [
            "java",
            "-Xmx2g",
            "-cp",
            cp,
            "ExportRightFeatures",
            str(corpus),
            str(feature_file),
        ],
        check=True,
    )
    data = json.loads(feature_file.read_text())
    records = data["cases"]
    names = data["names"]
    originalX, originalY, originalWeights, originalGroups = training_rows(data)
    originalWeights[originalGroups < len(trace_cases)] *= args.reference_weight
    X, y, weights, groups = augment(
        originalX, originalY, originalWeights, originalGroups, names
    )
    positive = [i for i, c in enumerate(records) if c["expected"]]
    negative = [i for i, c in enumerate(records) if not c["expected"]]

    def fit(ids, label):
        mask = np.isin(groups, ids)
        classifier = ExtraTreesClassifier(
            n_estimators=96,
            max_depth=12,
            min_samples_leaf=4,
            max_features=0.7,
            random_state=1811,
            n_jobs=2,
        )
        classifier.fit(X[mask], y[mask], sample_weight=weights[mask])
        model_file = work / (label + ".json")
        model = export_model(classifier, args.model_id, names, model_file)
        output = work / (label + "-grid.json")
        subprocess.run(
            [
                "java",
                "-Xmx2g",
                "-cp",
                cp,
                "ReplayRight",
                str(corpus),
                str(model_file),
                str(output),
            ],
            check=True,
        )
        return classifier, model, json.loads(output.read_text())

    def select(grid, ids):
        def key(item):
            rows = [item["rows"][i] for i in ids]
            return (
                sum(len(r["events"]) for r in rows if not r["expected"]),
                sum(
                    len(r["events"]) for r in rows if r["expected"] and not r["matched"]
                ),
                -sum(r["matched"] for r in rows),
                abs(item["confidence"] - 0.9)
                + abs(item["travel"] - 0.06)
                + abs(item["delay"] - 60) / 1000,
            )

        return min(grid, key=key)

    ids = list(range(len(records)))
    classifier, model, grid = fit(ids, "trained")
    best = select(grid, ids)
    (work / "best.json").write_text(json.dumps(best, indent=2))
    print(
        "training",
        best["matches"],
        "/",
        len(positive),
        "wrong",
        best["wrong"],
        "negative_events",
        best["fp"],
        flush=True,
    )
    heldout = []
    if args.folds >= 2:
        folds = list(
            StratifiedKFold(n_splits=args.folds, shuffle=True, random_state=1811).split(
                positive, [records[i]["expected"] for i in positive]
            )
        )
        for fold, (tr, te) in enumerate(folds):
            held_negative = [
                i for n, i in enumerate(negative) if n % args.folds == fold
            ]
            train = [positive[i] for i in tr] + [
                i for i in negative if i not in held_negative
            ]
            test = [positive[i] for i in te] + held_negative
            _, _, trial_grid = fit(train, "fold-" + str(fold))
            chosen = select(trial_grid, train)
            rows = [chosen["rows"][i] for i in test]
            heldout.extend(rows)
            print(
                "fold",
                fold,
                "heldout_matches",
                sum(r["matched"] for r in rows),
                "/",
                len(te),
                "heldout_negative_events",
                sum(len(r["events"]) for r in rows if not r["expected"]),
                flush=True,
            )
    (work / "heldout.json").write_text(json.dumps(heldout, indent=2))
    binary(model, args.output)
    metadata = {key: value for key, value in model.items() if key != "trees"}
    metadata.update(
        trees=len(model["trees"]),
        nodes=sum(len(t["feature"]) for t in model["trees"]),
        protocol="right-fist-open-continuous-v1",
        training=dict(
            positive_records=len(positive),
            personal_records=len(personal_cases),
            reference_weight=args.reference_weight,
            directions={
                d: sum(c["expected"] == d for c in records)
                for d in ("LEFT", "RIGHT", "UP", "DOWN")
            },
            negative_sessions=len(negative),
            negative_duration_s=sum(
                c["end_ns"] / 1e9 for c in cases if c["direction"] is None
            ),
            excluded_label_conflicts=len(args.exclude_id),
            learner="scikit-learn " + sklearn.__version__ + " ExtraTreesClassifier",
            seed=1811,
            max_depth=12,
            min_samples_leaf=4,
            max_features=0.7,
            augmentation="three training-only feature perturbations; original recording groups retained",
            matched=best["matches"],
            negative_events=best["fp"],
            record_group_folds=args.folds,
            held_out_matched=sum(r["matched"] for r in heldout) if heldout else None,
            held_out_negative_events=sum(
                len(r["events"]) for r in heldout if not r["expected"]
            )
            if heldout
            else None,
        ),
        parameters=dict(
            confidence=best["confidence"],
            minimum_travel_m=best["travel"],
            confirmation_ms=best["delay"],
            close_extension=0.65,
        ),
    )
    metadata["temporal_policy"] = dict(
        history_ms=2200,
        motion_windows_ms=[40, 60, 80, 120, 180, 260, 400, 600, 900, 1200],
        post_commit_shape_grace_ms=400,
        closing_confirmation_ms=30,
        tracking_gap_ms=150,
        pending_freshness_ms=80,
    )
    args.metadata.parent.mkdir(parents=True, exist_ok=True)
    args.metadata.write_text(json.dumps(metadata, indent=2) + "\n")
    if args.golden:
        indices = [
            *np.flatnonzero(originalY == 1)[
                :: max(1, int((originalY == 1).sum()) // 5)
            ][:5],
            *np.flatnonzero(originalY == 0)[
                :: max(1, int((originalY == 0).sum()) // 5)
            ][:5],
        ]
        vectors = originalX[indices]
        expected = classifier.predict_proba(vectors)[:, 1]
        args.golden.parent.mkdir(parents=True, exist_ok=True)
        args.golden.write_text(
            json.dumps(
                [
                    dict(features=x.tolist(), probability=float(p))
                    for x, p in zip(vectors, expected)
                ],
                separators=(",", ":"),
            )
            + "\n"
        )


if __name__ == "__main__":
    main()
