#!/usr/bin/env python3
"""One-shot capture and replay on the existing Debug Guest; no human UI steps."""
import argparse
import datetime
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import shlex
import signal
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.device_common import Adb, PACKAGE, RUNTIME_SERVICE
from lib.window_debug import debug_request

spec = importlib.util.spec_from_file_location('metadata_capture', ROOT / 'scripts/gpu-trace/device.py')
metadata = importlib.util.module_from_spec(spec)
spec.loader.exec_module(metadata)
MODEL = '/home/spatialdesktop/SpatialStudioTestCases/models/blender-reference/Avocado.blend'
MODEL_SHA = '2c7bccf65a1980a2d93027789d7694717c0ac57d60ce0bd4a8c281802dba8f91'


def save(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n')


def owned_directory(path):
    path = path.resolve()
    if path.parent != ROOT / 'tmp/spatial-device-debug' or not re.fullmatch(r'gpu-replay-\d{14}', path.name):
        raise ValueError('Expected generated replay directory')
    meta = json.loads((path / 'manifest.json').read_text())
    if meta['private'] != 'files/linux/home/.cache/' + path.name or meta['guest'] != '/home/spatialdesktop/.cache/' + path.name:
        raise ValueError('Unexpected device path')
    return path, meta


def private(adb, *args, check=True):
    return adb.shell(shlex.join(['run-as', PACKAGE, *args]), check=check)


def text_file(adb, meta, name):
    return private(adb, 'cat', meta['private'] + '/' + name, check=False)


def claim(out, operation):
    # A persistent exclusive marker prevents retries, including after interruption.
    with (out / (operation + '.used')).open('x') as stream:
        stream.write(datetime.datetime.now(datetime.timezone.utc).isoformat() + '\n')


def verify_uploads(adb, meta):
    for name, digest in meta['hashes'].items():
        actual = private(adb, 'sha256sum', meta['private'] + '/' + name).split()[0]
        if actual != digest:
            raise RuntimeError('Device diagnostic changed: ' + name)


def configuration(guest, scenario='startup'):
    if scenario not in ('startup', 'reload'):
        raise ValueError('Unknown capture scenario')
    shared = {'SPATIAL_GPU_TRACE_FILE': guest + '/gpu.jsonl'}
    trace = {'LD_PRELOAD': guest + '/libspatial_gpu_trace.so', 'VK_LAYER_PATH': guest}
    capture = dict(shared, GFXRECON_CAPTURE_FILE=guest + '/commands.gfxr',
                   GFXRECON_CAPTURE_FILE_TIMESTAMP='false', GFXRECON_CAPTURE_FILE_FLUSH='true',
                   GFXRECON_MEMORY_TRACKING_MODE='page_guard', GFXRECON_CAPTURE_ENVIRONMENT='',
                   GFXRECON_CAPTURE_PROCESS_NAME='blender', GFXRECON_LOG_LEVEL='warning',
                   SPATIAL_GPU_REPLAY_SCENARIO=scenario)
    return {
        'capture': {'argv': ['/usr/lib/blender/blender', '--disable-autoexec', '--gpu-backend', 'opengl', *([MODEL] if scenario == 'startup' else []),
                             '--python', guest + '/auto_select.py'], 'environment': capture,
                    'prepend': dict(trace, VK_INSTANCE_LAYERS='VK_LAYER_SPATIAL_gpu_trace:VK_LAYER_LUNARG_gfxreconstruct')},
        'replay': {'argv': [guest + '/gfxrecon-replay', '--swapchain', 'offscreen', '--sgfs', '0', guest + '/commands.gfxr'],
                   'environment': shared, 'prepend': dict(trace, VK_INSTANCE_LAYERS='VK_LAYER_SPATIAL_gpu_trace')},
        'info': {'argv': [guest + '/gfxrecon-info', '--version']},
    }


def stage(adb, scenario):
    if 'DEBUGGABLE' not in adb.shell('dumpsys package ' + PACKAGE):
        raise RuntimeError('Debug APK required')
    run = 'gpu-replay-' + datetime.datetime.now(datetime.timezone.utc).strftime('%Y%m%d%H%M%S')
    out = ROOT / 'tmp/spatial-device-debug' / run
    out.mkdir(mode=0o700, parents=True, exist_ok=False)
    guest, device = '/home/spatialdesktop/.cache/' + run, 'files/linux/home/.cache/' + run
    actual = private(adb, 'sha256sum', 'files/linux/home/SpatialStudioTestCases/models/blender-reference/Avocado.blend').split()[0]
    if actual != MODEL_SHA:
        raise RuntimeError('Reference model changed; refusing to capture other content')
    private(adb, 'mkdir', '-m', '700', device)
    files = [(ROOT / 'tmp/gpu-replay/bin' / name, name) for name in
             ['libVkLayer_gfxreconstruct.so', 'gfxrecon-replay', 'gfxrecon-info', 'gfxrecon-convert']]
    files += [(ROOT / 'tmp/gpu-trace/libspatial_gpu_trace.so', 'libspatial_gpu_trace.so')]
    files += [(ROOT / 'scripts/gpu-replay' / name, name) for name in ['auto_select.py', 'exec_guest.py']]
    for name, config in configuration(guest, scenario).items():
        save(out / (name + '.json'), config)
        files.append((out / (name + '.json'), name + '.json'))
    for name, library in [('metadata-layer', 'libspatial_gpu_trace.so'), ('capture-layer', 'libVkLayer_gfxreconstruct.so')]:
        layer = {'file_format_version': '1.1.2', 'layer': {
            'name': 'VK_LAYER_SPATIAL_gpu_trace' if name == 'metadata-layer' else 'VK_LAYER_LUNARG_gfxreconstruct',
            'type': 'GLOBAL', 'library_path': './' + library, 'api_version': '1.4.363',
            'implementation_version': '1', 'description': 'Scoped diagnostic capture'}}
        save(out / (name + '.json'), layer)
        files.append((out / (name + '.json'), name + '.json'))
    meta = {'run': run, 'out': str(out.relative_to(ROOT)), 'guest': guest, 'private': device, 'hashes': {},
            'modelSha256': MODEL_SHA, 'scenario': scenario, 'captureBudget': 1, 'replayBudget': 1, 'maxSeconds': 180,
            'authorization': 'User requested capture and automated replay of Blender GPU workload',
            'diagnosticOnly': True}
    save(out / 'manifest.json', meta)
    for local, name in files:
        metadata.upload(adb, local, device + '/' + name)
        meta['hashes'][name] = hashlib.sha256(local.read_bytes()).hexdigest()
    verify_uploads(adb, meta)
    private(adb, 'chmod', '700', *[device + '/' + name for name in ['gfxrecon-replay', 'gfxrecon-info', 'gfxrecon-convert']])
    save(out / 'manifest.json', meta)
    probe(adb, out, meta)


def probe(adb, out, meta):
    verify_uploads(adb, meta)
    adb.shell('am start -n ' + PACKAGE + '/.platform.LaunchActivity')
    time.sleep(2)
    metadata.start_service(adb, ['/usr/bin/python', meta['guest'] + '/exec_guest.py', 'info'])
    for _ in range(25):
        raw = text_file(adb, meta, 'info.stdout')
        if 'GFXReconstruct' in raw:
            (out / 'tool-version.txt').write_text(raw)
            meta['toolProbePassed'] = True
            save(out / 'manifest.json', meta)
            print(out.relative_to(ROOT), flush=True)
            return
        time.sleep(1)
    raise RuntimeError('ARM tool launch not confirmed; no GPU capture attempted')


def stop_owned(adb, meta, binary):
    for pid in adb.shell('pidof ' + binary, check=False).split():
        if not pid.isdigit():
            continue
        command = private(adb, 'cat', '/proc/' + pid + '/cmdline', check=False)
        if meta['guest'] + '/' in command:
            private(adb, 'kill', '-TERM', pid, check=False)


def pull(adb, out, meta):
    # Resource capture stays private and binary; never convert it into console output.
    names = ['commands.gfxr', 'automation.jsonl', 'capture.stdout', 'replay.stdout', 'info.stdout']
    report = []
    for name in names:
        path = meta['private'] + '/' + name
        size = private(adb, 'stat', '-c', '%s', path, check=False).strip()
        if not size.isdigit():
            continue
        if int(size) > 3 * 1024**3:
            raise RuntimeError('Unexpected capture size')
        dest = out / name
        with dest.open('wb') as target:
            subprocess.run([str(adb.executable), '-s', adb.serial, 'exec-out', shlex.join(['run-as', PACKAGE, 'cat', path])],
                           stdout=target, stderr=subprocess.PIPE, timeout=180, check=True)
        dest.chmod(0o600)
        if dest.stat().st_size != int(size):
            raise RuntimeError('Capture changed while copying: ' + name)
        with dest.open('rb') as source:
            digest = hashlib.file_digest(source, 'sha256').hexdigest()
        if private(adb, 'sha256sum', path).split()[0] != digest:
            raise RuntimeError('Capture transfer hash mismatch')
        report.append({'file': name, 'bytes': dest.stat().st_size, 'sha256': digest})
    save(out / 'transfer-verification.json', report)
    print(json.dumps(report), flush=True)


def run(adb, out, meta, operation):
    if not meta.get('toolProbePassed'):
        raise RuntimeError('ARM tool probe required')
    if adb.shell('pidof blender', check=False).strip() or adb.shell('pidof gfxrecon-replay', check=False).strip():
        raise RuntimeError('An existing Blender/replay process must be preserved')
    verify_uploads(adb, meta)
    adb.start_app()
    if operation == 'replay':
        if not (out / 'inspection.json').exists() or json.loads((out / 'inspection.json').read_text()).get('exitCode') != 0:
            raise RuntimeError('A structurally valid capture is required before GPU replay')
        with (out / 'commands.gfxr').open('rb') as source:
            expected = hashlib.file_digest(source, 'sha256').hexdigest()
        if private(adb, 'sha256sum', meta['private'] + '/commands.gfxr').split()[0] != expected:
            raise RuntimeError('Replay input hash mismatch')
    claim(out, operation)
    collection = out / (operation + '-logs')
    collection.mkdir(mode=0o700)
    monitor = subprocess.Popen([sys.executable, str(Path(__file__).resolve()), 'monitor', '--directory', str(out), '--collection', operation],
                               stdout=(out / 'monitor.stdout').open('w'), stderr=subprocess.STDOUT)
    started = time.monotonic()
    while not (collection / 'monitor-ready').exists():
        if monitor.poll() is not None or time.monotonic() - started > 40:
            raise RuntimeError('External collector did not become ready')
        time.sleep(0.5)
    # Monitor may update PID fields; retain them before saving anything else.
    meta = json.loads((collection / 'manifest.json').read_text())
    host = adb.shell('pidof ' + PACKAGE).strip()
    binary = 'blender' if operation == 'capture' else 'gfxrecon-replay'
    appeared, armed, shown, ended, capture_surface = False, False, False, False, False
    load_armed, first_finished_at, loaded_at, selections_armed = False, None, None, 0
    scenario = meta.get('scenario', 'startup')
    window = None
    print('START_' + operation.upper(), flush=True)
    try:
        argv = ['/usr/bin/python', meta['guest'] + '/exec_guest.py', operation]
        metadata.start_service(adb, argv, diagnostic=True)
        while time.monotonic() - started < meta['maxSeconds']:
            if adb.shell('pidof ' + PACKAGE, check=False).strip() != host:
                print('GPU_HOST_EXIT_STOP', flush=True)
                break
            pids = adb.shell('pidof ' + binary, check=False).split()
            appeared = appeared or bool(pids)
            if appeared and not pids:
                ended = True
                break
            if operation == 'capture':
                raw = text_file(adb, meta, 'automation.jsonl')
                if 'automation_ready' in raw and window is None:
                    windows = debug_request(adb, 'list-windows')['windows']
                    own = [item for item in windows if str(item.get('peerPid')) in pids]
                    if len(own) == 1:
                        window = own[0]['windowId']
                        meta['windowId'] = window
                        save(out / 'manifest.json', meta)
                if window and not shown:
                    save(out / 'show-window.json', debug_request(adb, 'show-window', window))
                    shown = True
                if shown and not capture_surface and time.monotonic() - started > 20:
                    shot = debug_request(adb, 'capture-window', window)
                    save(out / 'surface.json', shot)
                    if shot.get('result') == 'ok':
                        remote = shot.get('relativePath', '')
                        if not re.fullmatch(r'cache/window-captures/[a-zA-Z0-9-]+\.png', remote):
                            raise RuntimeError('Unexpected screenshot path')
                        (out / 'surface.png').write_bytes(adb.command(['exec-out', shlex.join(['run-as', PACKAGE, 'cat', remote])], binary=True).stdout)
                        private(adb, 'rm', '--', remote)
                        capture_surface = True
                if scenario == 'reload' and capture_surface and not load_armed:
                    private(adb, 'touch', meta['private'] + '/load.once')
                    load_armed = True
                    print('AUTO_LOAD_ARMED_ONCE', flush=True)
                if scenario == 'reload' and loaded_at is None and 'load_end' in raw:
                    loaded_at = time.monotonic()
                ready = (scenario == 'startup' and time.monotonic() - started > 30) or (loaded_at is not None and time.monotonic() - loaded_at > 80)
                if capture_surface and not armed and ready:
                    private(adb, 'touch', meta['private'] + '/select-1.once')
                    armed = True
                    selections_armed = 1
                    print('AUTO_SELECT_ARMED_ONCE', flush=True)
                if scenario == 'reload' and selections_armed == 1 and 'selection_end' in raw:
                    if first_finished_at is None:
                        first_finished_at = time.monotonic()
                    elif time.monotonic() - first_finished_at >= 2:
                        private(adb, 'touch', meta['private'] + '/select-2.once')
                        selections_armed = 2
                        print('AUTO_SECOND_SELECT_ARMED_ONCE', flush=True)
            time.sleep(2)
    finally:
        stop_owned(adb, meta, binary)
        # Finish once, including crash recovery tail, with no automatic application restart.
        lost = adb.shell('pidof ' + PACKAGE, check=False).strip() != host
        if lost:
            try:
                monitor.wait(timeout=95)
            except subprocess.TimeoutExpired:
                monitor.send_signal(signal.SIGTERM)
        else:
            monitor.send_signal(signal.SIGTERM)
        try:
            monitor.wait(timeout=35)
        except subprocess.TimeoutExpired:
            monitor.kill()
        save(out / (operation + '-result.json'), {'processAppeared': appeared, 'processEnded': ended,
             'hostExit': lost,
             'selectionArmedOnce': armed, 'selectionsArmed': selections_armed, 'seconds': time.monotonic() - started})
        pull(adb, out, meta)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('operation', choices=['stage', 'probe', 'capture', 'replay', 'monitor', 'pull', 'info'])
    parser.add_argument('--directory', type=Path)
    parser.add_argument('--collection', choices=['capture', 'replay'])
    parser.add_argument('--scenario', choices=['startup', 'reload'], default='startup')
    args = parser.parse_args()
    os.chdir(ROOT)
    os.umask(0o077)
    adb = Adb.connect(wait_seconds=10)
    if args.operation == 'stage':
        stage(adb, args.scenario)
        return
    if args.directory is None:
        parser.error('--directory required')
    out, meta = owned_directory(args.directory)
    if args.operation == 'probe':
        probe(adb, out, meta)
    elif args.operation == 'monitor':
        if not args.collection:
            parser.error('--collection required for monitor')
        metadata.monitor(adb, out / (args.collection + '-logs'), meta)
    elif args.operation in ('capture', 'replay'):
        run(adb, out, meta, args.operation)
    elif args.operation == 'pull':
        pull(adb, out, meta)
    else:
        # Output path is unique so the exec wrapper cannot silently reuse a previous result.
        config = {'argv': [meta['guest'] + '/gfxrecon-info', meta['guest'] + '/commands.gfxr']}
        save(out / 'inspect.json', config)
        metadata.upload(adb, out / 'inspect.json', meta['private'] + '/inspect.json')
        script = 'import json,subprocess; from pathlib import Path; p=Path(' + repr(meta['guest']) + '); r=subprocess.run(json.loads((p/"inspect.json").read_text())["argv"],capture_output=True); (p/"inspect.stdout").write_bytes(r.stdout+r.stderr); (p/"inspect.exit").write_text(str(r.returncode))'
        # Runtime's argv array uses commas as separators, so stage the Python snippet.
        (out / 'inspect.py').write_text(script + '\n')
        metadata.upload(adb, out / 'inspect.py', meta['private'] + '/inspect.py')
        metadata.start_service(adb, ['/usr/bin/python', meta['guest'] + '/inspect.py'])
        for _ in range(60):
            code = text_file(adb, meta, 'inspect.exit').strip()
            if re.fullmatch(r'-?\d+', code):
                raw = text_file(adb, meta, 'inspect.stdout')
                (out / 'inspect.stdout').write_text(raw)
                save(out / 'inspection.json', {'exitCode': int(code)})
                print('INFO_FINISHED exit=' + code, flush=True)
                return
            time.sleep(1)
        raise RuntimeError('Capture inspection not finished')


if __name__ == '__main__':
    main()
