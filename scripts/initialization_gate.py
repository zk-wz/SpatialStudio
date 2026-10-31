#!/usr/bin/env python3
"""在独立 Debug 安装中运行真实首次初始化，不清除正常应用数据。"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import time

from lib.device_common import Adb, DeviceError, PACKAGE, REPO_ROOT
from lib.window_debug import debug_request

GATE_PACKAGE = PACKAGE + '.initialization'
ACTIVITY = GATE_PACKAGE + '/com.zkwz.spatialstudio.platform.LaunchActivity'
SERVICE = GATE_PACKAGE + '/com.zkwz.spatialstudio.supervisor.RuntimeProbeService'
STATE = REPO_ROOT / 'tmp/initialization-gate/run.json'


def write(value):
    STATE.parent.mkdir(parents=True, exist_ok=True)
    STATE.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n')


def sdk_tool(name):
    root = os.environ.get('ANDROID_SDK_ROOT') or os.environ.get('ANDROID_HOME')
    if not root:
        raise DeviceError('请先加载 scripts/lib/linux-common.sh')
    matches = sorted((Path(root) / 'build-tools').glob('*/' + name))
    if not matches:
        raise DeviceError('SDK缺少 ' + name)
    return matches[-1]


def prepare(adb, apk):
    if apk.is_symlink() or not apk.is_file() or not apk.resolve().is_relative_to(REPO_ROOT):
        raise DeviceError('APK必须是项目内普通文件')
    metadata = subprocess.check_output([str(sdk_tool('aapt2')), 'dump', 'badging', str(apk)], text=True)
    if f"package: name='{GATE_PACKAGE}'" not in metadata or 'application-debuggable' not in metadata:
        raise DeviceError('只接受独立初始化验证 Debug APK，拒绝正常应用或Release')
    if 'package:' in adb.shell(shlex.join(['pm', 'path', GATE_PACKAGE]), check=False):
        raise DeviceError('验证应用已存在；先核对既有运行记录，不自动清除数据')
    state = dict(schemaVersion=1, package=GATE_PACKAGE, created=False, apkSha256=hashlib.file_digest(apk.open('rb'), 'sha256').hexdigest())
    write(state)
    adb.command(['install', '-r', str(apk)], timeout=240)
    state['created'] = True
    write(state)
    adb.shell(shlex.join(['am', 'start', '-n', ACTIVITY]))
    cold = debug_request(adb, 'environment_preparation_state', package=GATE_PACKAGE)
    if cold['rootfsState'] != 'ABSENT' or cold['phase'] != 'IDLE':
        raise DeviceError('验证安装不是全新空白状态')
    state['coldState'] = cold
    write(state)
    started = debug_request(adb, 'environment_initialization_start', package=GATE_PACKAGE)
    if started.get('result') != 'ok':
        raise DeviceError('空白初始化请求被拒绝；保留现场，不重发安装')
    deadline = time.monotonic() + 2400
    previous = None
    while time.monotonic() < deadline:
        status = debug_request(adb, 'environment_preparation_state', package=GATE_PACKAGE)
        phase = (status['phase'], status['rootfsState'], status['sessionState'])
        if phase != previous:
            print(json.dumps(dict(phase=phase[0], rootfs=phase[1], session=phase[2])), flush=True)
            previous = phase
        state['latestState'] = status
        write(state)
        if phase[0] == 'SUCCEEDED':
            print('首次初始化成功，尚须执行默认关联和图形操作验证', flush=True)
            return
        if phase[0] in ('PREPARE_FAILED', 'REFRESH_FAILED', 'FAILED', 'CANCELLED'):
            raise DeviceError('首次初始化未完成：' + phase[0])
        time.sleep(3)
    raise DeviceError('初始化等待超时；保留验证应用和现场，不重发安装')


def cleanup(adb):
    state = json.loads(STATE.read_text())
    if state.get('package') != GATE_PACKAGE or not state.get('created') or state.get('cleaned'):
        raise DeviceError('没有本轮创建验证安装的记录，拒绝卸载')
    # The normal product package is never a cleanup target.
    adb.shell(shlex.join(['am', 'force-stop', GATE_PACKAGE]))
    adb.command(['uninstall', GATE_PACKAGE], timeout=90)
    state['cleaned'] = True
    write(state)
    print('仅清理本轮独立验证安装，正常应用保持', flush=True)


def main():
    global GATE_PACKAGE, ACTIVITY, SERVICE, STATE
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--id', default='initialization', help='独立Debug安装标识：initialization或initialization.<名称>')
    sub = parser.add_subparsers(dest='operation', required=True)
    start = sub.add_parser('prepare')
    start.add_argument('--apk', required=True, type=Path)
    sub.add_parser('state')
    sub.add_parser('cleanup')
    args = parser.parse_args()
    if not re.fullmatch(r'initialization(?:\.[a-z][a-z0-9]{0,19})?', args.id):
        raise DeviceError('非法初始化验证标识')
    GATE_PACKAGE = PACKAGE + '.' + args.id
    ACTIVITY = GATE_PACKAGE + '/com.zkwz.spatialstudio.platform.LaunchActivity'
    SERVICE = GATE_PACKAGE + '/com.zkwz.spatialstudio.supervisor.RuntimeProbeService'
    directory = 'initialization-gate' if args.id == 'initialization' else 'initialization-gate-' + args.id
    STATE = REPO_ROOT / 'tmp' / directory / 'run.json'
    adb = Adb.connect()
    if args.operation == 'prepare':
        prepare(adb, args.apk)
    elif args.operation == 'cleanup':
        cleanup(adb)
    else:
        print(json.dumps(debug_request(adb, 'environment_preparation_state', package=GATE_PACKAGE), ensure_ascii=False))


if __name__ == '__main__':
    main()
