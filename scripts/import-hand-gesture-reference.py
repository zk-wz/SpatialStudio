#!/usr/bin/env python3
"""显式导入获授权的手势参考数据；生产手形派生，保留缺失视野和真实手别，不操作设备。"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import runpy
import subprocess
import tarfile


SHAPE_RUNNER = r'''
import java.io.*;
import java.util.*;
import org.json.*;
import com.zkwz.spatialstudio.windowhost.*;
public final class ReferenceShape {
    public static void main(String[] args) throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(System.in));
        String line;
        while ((line = r.readLine()) != null) {
            JSONObject c = new JSONObject(line);
            JSONArray frames = c.getJSONArray("frames");
            for (int i = 0; i < frames.length(); i++) {
                JSONArray f = frames.getJSONArray(i);
                if (f.length() > 9 && f.isNull(7)) {
                    JSONArray raw = f.getJSONArray(9);
                    List<HandMotionPoint> points = new ArrayList<>();
                    for (int n = 0; n < raw.length(); n++) {
                        JSONArray p = raw.optJSONArray(n);
                        points.add(p == null ? null : new HandMotionPoint((float)p.getDouble(0), (float)p.getDouble(1), (float)p.getDouble(2)));
                    }
                    Float extension = HandFingerShape.INSTANCE.extension(points);
                    f.put(7, extension == null ? JSONObject.NULL : extension);
                }
                while (f.length() > 9) f.remove(9);
            }
            System.out.println(c);
        }
    }
}
'''


def normalize(case):
    """Remove global translation; do not transform the real view-local position or viewer axis."""
    origin = next((f[2] for f in case['frames'] if f[2] is not None), None)
    for frame in case['frames']:
        if frame[2] is not None:
            frame[2] = [x - o for x, o in zip(frame[2], origin)]
    case.pop('id', None)
    case['parameter_revision'] = 0
    digest = hashlib.sha256(json.dumps(case, sort_keys=True, separators=(',', ':')).encode()).hexdigest()[:20]
    case['id'] = f"reference:{case['hand']}:{case['direction'] or 'NO_INTENT'}:{digest}"
    return case


def negative_cases(path):
    load = runpy.run_path(str(Path(__file__).with_name('replay-hand-gesture-traces.py')))['load_records']
    for record in load(path, None, None):
        header = record['header']
        if header.get('mode') != 'NO_INTENT' or not record['end'].get('complete'):
            continue
        # Disabled hands were never online trials. Preserve only hands actually enabled in this recording.
        for hand in header.get('enabled_hands', ['RIGHT']):
            raw = {(r.get('hand', 'RIGHT'), r.get('sample_ns')): r for r in record['rows'] if r.get('kind') == 'raw'}
            frames = []
            for r in record['rows']:
                if r.get('kind') not in ('frame', 'hand_frame') or r.get('hand', 'RIGHT') != hand:
                    continue
                missing = r.get('enabled') is False or r.get('palm') is None or r.get('viewer_right') is None
                if not missing and not r.get('new_sample'):
                    continue
                joints = {j['index']: j.get('position') for j in raw.get((hand, r.get('sample_ns')), {}).get('joints', [])}
                fingers = [joints.get(f'{finger}_{bone}') for finger in ('MIDDLE', 'RING', 'LITTLE')
                           for bone in ('PROXIMAL', 'INTERMEDIATE', 'DISTAL', 'TIP')]
                frames.append([r['t_ns'], r['sample_ns'] - header['started_ns'] if r.get('sample_ns') is not None else r['t_ns'], None if missing else r['palm'],
                               None if missing else r['viewer_right'], r.get('palm_tilt_degrees'),
                               r.get('pinch_strength'), r.get('pinch_separation_ratio'), r.get('finger_extension'),
                               r.get('hand_view_local'), fingers])
            if frames:
                # The recorded model is provenance only; absent old fields retain the codec's original defaults.
                p = header.get('hand_parameters', {}).get(hand, header.get('parameters', {}))
                keys = ('travel_m', 'direction_ratio', 'upright_enter_degrees', 'upright_exit_degrees', 'straightness',
                        'short_travel_m', 'short_speed_mps', 'short_direction_ratio', 'pinch_enter_strength',
                        'pinch_exit_strength', 'pinch_close_ratio', 'pinch_open_ratio')
                recorded = [p[k] for k in keys] if all(k in p for k in keys) else []
                yield dict(direction=None, hand=hand, cue_ns=0, end_ns=record['end']['t_ns'], frames=frames,
                           view_required=header.get('view_required', False), recorded_model=recorded,
                           model_id=header.get('algorithm', 'unknown'), parameter_revision=0,
                           source_schema=header.get('schema'), evidence='full_view_and_motion' if header.get('view_required') else 'legacy_motion_only')


def derive_shapes(cases, work):
    root = Path(__file__).resolve().parent.parent
    cache = Path(os.environ.get('GRADLE_USER_HOME', Path.home() / '.gradle')) / 'caches/modules-2/files-2.1'
    jars = [sorted((cache / name).glob(pattern))[-1] for name, pattern in (
        ('org.jetbrains.kotlin/kotlin-stdlib', '*/*/kotlin-stdlib-*.jar'), ('org.json/json', '*/*/*.jar'))]
    cp = os.pathsep.join(map(str, [root / 'SpatialStudio/spatial-window-host/build/tmp/kotlin-classes/debug', *jars, work]))
    java = work / 'ReferenceShape.java'
    java.write_text(SHAPE_RUNNER)
    subprocess.run(['javac', '-cp', cp, '-d', str(work), str(java)], check=True)
    result = subprocess.run(['java', '-cp', cp, 'ReferenceShape'], input='\n'.join(json.dumps(c) for c in cases),
                            capture_output=True, text=True, check=True)
    return [json.loads(line) for line in result.stdout.splitlines()]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--positive-profiles', type=Path, action='append', default=[])
    parser.add_argument('--negative-traces', type=Path, action='append', default=[])
    parser.add_argument('--append', type=Path, help='保留已有参考并去重增量合并')
    parser.add_argument('--default-model', type=Path, help='已完整回放的内置初始参数JSON数组或model字段')
    parser.add_argument('--revision', type=int, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    root = Path(__file__).resolve().parent.parent
    work = root / 'tmp/hand-gesture-reference-import'
    work.mkdir(parents=True, exist_ok=True)
    header = {'schema': 1, 'revision': args.revision}
    existing = []
    if args.append:
        lines = args.append.read_text().splitlines()
        header.update(json.loads(lines[0])); existing = [json.loads(line) for line in lines[1:] if line.strip()]
    imported = []
    for path in args.positive_profiles:
        with tarfile.open(path) as archive:
            for member in archive:
                if not member.isfile() or not member.name.endswith('.json'):
                    continue
                source = json.load(archive.extractfile(member))
                if Path(member.name).name == 'RIGHT-settings.json':
                    header['default_model'] = source['model']
                for c in source.get('cases', []):
                    c['hand'] = Path(member.name).stem.split('-')[0]
                    c['evidence'] = 'full_view_and_motion' if c.get('view_required') else 'legacy_motion_only'
                    imported.append(c)
    for path in args.negative_traces:
        imported.extend(negative_cases(path))
    # Exact original joint samples supply missing extension through the production implementation.
    imported = derive_shapes(imported, work) if imported else []
    merged = {c['id']: c for c in existing}
    merged.update((c['id'], c) for c in map(normalize, imported))
    if args.default_model:
        selected = json.loads(args.default_model.read_text())
        header['default_model'] = selected['model'] if isinstance(selected, dict) else selected
    header['revision'] = args.revision
    header['provenance'] = '用户显式授权的参考；无意图保留完整会话；缺失视野保持缺失；清空个人数据不修改参考'
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text('\n'.join(json.dumps(c, ensure_ascii=False, separators=(',', ':')) for c in [header, *merged.values()]) + '\n')
    print(json.dumps({'positive': sum(c['direction'] is not None for c in merged.values()),
                      'negative': sum(c['direction'] is None for c in merged.values()), 'revision': args.revision}))


if __name__ == '__main__':
    main()
