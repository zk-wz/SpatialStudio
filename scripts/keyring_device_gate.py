#!/usr/bin/env python3
"""只在本轮独立初始化Debug安装验证真实凭据存取与迁移，不操作用户保险箱。"""
import argparse
import json
from pathlib import Path
import re
import shlex
import subprocess
import time
import uuid

from lib.device_common import Adb, DeviceError, PACKAGE, REPO_ROOT
from lib.window_debug import debug_request, debug_windows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--id', required=True)
    args = parser.parse_args()
    if not re.fullmatch(r'initialization\.[a-z][a-z0-9]{0,19}', args.id):
        raise DeviceError('只允许有独立后缀的初始化验证安装')
    package = PACKAGE + '.' + args.id
    record = REPO_ROOT / 'tmp' / ('initialization-gate-' + args.id) / 'run.json'
    owned = json.loads(record.read_text())
    if owned.get('package') != package or not owned.get('created') or owned.get('cleaned'):
        raise DeviceError('缺少本轮创建记录，不操作既有安装')
    adb = Adb.connect()
    if 'DEBUGGABLE' not in adb.shell('dumpsys package ' + package):
        raise DeviceError('只允许Debug安装')
    adb.shell(shlex.join(['am', 'start', '-W', '-n', package + '/com.zkwz.spatialstudio.platform.LaunchActivity']))
    folder = REPO_ROOT / 'tmp/keyring-final'
    folder.mkdir(exist_ok=True)
    sysroot = REPO_ROOT / 'tools/arch-arm-sysroot'
    probe = folder / 'credential-probe'
    subprocess.run(['zig', 'cc', '-target', 'aarch64-linux-gnu', '--sysroot', str(sysroot), '-std=c11', '-O2', '-Wall', '-Wextra', '-Werror',
                    '-I' + str(sysroot / 'usr/include/glib-2.0'), '-I' + str(sysroot / 'usr/lib/glib-2.0/include'), '-I' + str(sysroot / 'usr/include/libsecret-1'),
                    str(REPO_ROOT / 'scripts/tests/keyring-credential.c'), *[str(sysroot / ('usr/lib/lib' + name + '.so')) for name in ('secret-1', 'gio-2.0', 'gobject-2.0', 'glib-2.0')], '-o', str(probe)], check=True)
    fixture = 'spatial-keyring-' + uuid.uuid4().hex
    remote = '/data/local/tmp/' + fixture
    _, guest_home, private_home = adb.guest_account(package)
    home = private_home + '/.cache/' + fixture
    guest = guest_home + '/.cache/' + fixture
    service = package + '/com.zkwz.spatialstudio.supervisor.RuntimeProbeService'
    checks = []

    def check(name, condition):
        checks.append({'name': name, 'passed': bool(condition)})
        print(('PASS ' if condition else 'FAIL ') + name, flush=True)
        if not condition:
            raise DeviceError(name)

    def state():
        return debug_request(adb, 'credential_keyring_state', package=package, timeout=35)['readiness']

    def start_runtime():
        adb.start_service(service, 'com.zkwz.spatialstudio.action.service.START_RUNTIME')
        for _ in range(30):
            if debug_request(adb, 'environment_preparation_state', package=package)['sessionState'] == 'RUNNING':
                return
            time.sleep(.25)
        raise DeviceError('验证会话未启动')

    def launch(operation, tag):
        output = home + '.out'
        adb.shell(shlex.join(['run-as', package, 'rm', '-f', output]))
        command = shlex.join([guest, operation, tag]) + ' > ' + shlex.quote(guest + '.out')
        adb.start_service(service, 'com.zkwz.spatialstudio.action.service.LAUNCH_ARGV', ['--esa', 'argv', '/usr/bin/bash,-c,' + command])
        # The library access is a normal uid1000 client on the same product bus.
        for _ in range(60):
            result = adb.shell(shlex.join(['run-as', package, 'cat', output]), check=False).strip()
            if result in ('PASS', 'FAIL'):
                return result == 'PASS'
            time.sleep(.5)
        return False

    try:
        start_runtime()
        check('initialized default is automatically unlocked', state() == 'READY')
        adb.shell(shlex.join(['run-as', package, 'mkdir', '-p', private_home + '/.cache']))
        adb.command(['push', str(probe), remote])
        adb.shell(shlex.join(['run-as', package, 'cp', remote, home]))
        adb.shell(shlex.join(['run-as', package, 'chmod', '700', home]))
        check('store real credential without a prompt', launch('store', fixture))
        check('read credential without exposing its value', launch('lookup', fixture))
        check('create and lock the canned legacy collection', launch('legacy-create', fixture + '-legacy'))
        check('locked legacy is reported without switching default', state() == 'LEGACY_LOCKED')
        check('unlock only the canned legacy fixture', launch('legacy-unlock', fixture + '-legacy'))
        time.sleep(2)
        check('normal unlock permits verified migration', state() == 'READY')
        check('migrated credential is readable', launch('lookup', fixture + '-legacy'))
        check('original managed credential is retained', launch('lookup', fixture))
        # Only this owned verification app is stopped; normal app/windows are untouched.
        adb.shell(shlex.join(['am', 'force-stop', package]))
        adb.shell(shlex.join(['am', 'start', '-n', package + '/com.zkwz.spatialstudio.platform.LaunchActivity']))
        start_runtime()
        check('session restart automatically unlocks the same default', state() == 'READY')
        check('credential survives restart', launch('lookup', fixture))
        check('migrated credential survives restart', launch('lookup', fixture + '-legacy'))
        check('original encrypted legacy collection is preserved', launch('legacy-preserved', fixture + '-legacy'))
        check('no authentication prompt windows created', all(w.get('appId') != 'gcr-prompter' for w in debug_windows(adb, package=package)))
        check('remove canned credential', launch('clear', fixture))
        check('remove migrated canned credential', launch('clear', fixture + '-legacy'))
    finally:
        adb.shell(shlex.join(['run-as', package, 'rm', '-f', home, home + '.out']), check=False)
        adb.shell(shlex.join(['rm', '-f', remote]), check=False)
        (folder / 'device-checks.json').write_text(json.dumps(checks, indent=2) + '\n')


if __name__ == '__main__':
    main()
