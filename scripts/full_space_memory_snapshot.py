#!/usr/bin/env python3
"""低频采样：记录自有 PID 内存与可选的 Shared 端点或 Full 租约，不读标题、输入或像素。"""

import argparse
import json
import re
import time
from pathlib import Path

from device_debug import REMOTE_RESULT_DIR, provider_call, remove_remote, request_id, wait_result
from lib.device_common import PACKAGE, Adb


def snapshot(adb, extra_pids, stage, shared):
    host = adb.shell(f'pidof {PACKAGE}', check=False)
    host_pids = [int(v) for v in host.split() if v.isdecimal()]
    result = {'hostPids': host_pids, 'processes': {}, 'uptimeStart': adb.shell('cat /proc/uptime').split()[0]}
    for pid in dict.fromkeys(host_pids + extra_pids):
        # Without --local, ActivityThread.dumpMemInfo calls Runtime.gc() in the measured app.
        stats = adb.shell(f'dumpsys meminfo --local -s {pid}', check=False)
        summary = {}
        for label, first, second in re.findall(r'^[ \t]*(Java Heap|Native Heap|Code|Stack|Graphics|Private Other|System|Unknown):[ \t]+(\d+)(?:[ \t]+(\d+))?', stats, re.MULTILINE):
            if label == 'Unknown':  # Android places this single value in the RSS column.
                summary[label] = {'pssKiB': None, 'rssKiB': int(first)}
            else:
                summary[label] = {'pssKiB': int(first), 'rssKiB': int(second) if second else None}
        totals = dict(re.findall(r'TOTAL (PSS|RSS|SWAP PSS|SWAP \(KB\)):\s*(\d+)', stats))
        result['processes'][pid] = {'appSummary': summary, 'totalsKiB': {k: int(v) for k, v in totals.items()}}
    meminfo = adb.shell('cat /proc/meminfo')
    result['systemKiB'] = {k: int(v) for k, v in re.findall(r'^(MemAvailable|SwapFree|SReclaimable|Shmem|DmaBuf):\s*(\d+) kB', meminfo, re.MULTILINE)}
    if shared and host_pids:
        rid = request_id('perf-shared')
        try:
            provider_call(adb, 'shared_perf_state', rid)
            result['shared'] = wait_result(adb, rid)['shared']
        finally:
            remove_remote(adb, f'{REMOTE_RESULT_DIR}/{rid}.json')
    if stage and host_pids:
        rid = request_id('perf-state')
        try:
            provider_call(adb, 'model_workspace_state', rid)
            state = wait_result(adb, rid)
            desktop = state['desktop']
            frozen = desktop['frozenFrames']
            fields = ('host', 'minimized', 'width', 'height', 'contentWidth', 'contentHeight', 'targetsCreated', 'gpuLeaves', 'hostFrames')
            result['stage'] = {
                'mode': state['stageMode'],
                'desktopMode': desktop['mode'],
                'counts': desktop['counts'],
                'surfaceTargets': state.get('ownerTrackedSurfaceTargets'),
                'frozen': {k: v for k, v in frozen.items() if k != 'images'},
                'windows': [{k: window.get(k) for k in fields} for window in state['windows']],
            }
        finally:
            remove_remote(adb, f'{REMOTE_RESULT_DIR}/{rid}.json')
    result['uptimeEnd'] = adb.shell('cat /proc/uptime').split()[0]
    return result


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('output', type=Path, help='当前项目 tmp 下该项采集的快照文件')
    p.add_argument('--serial', default='')
    p.add_argument('--pid', action='append', type=int, default=[], help='已确认归属的 Guest/worker PID，可多次传入')
    p.add_argument('--stage', action='store_true', help='在应用已启动的情况下读取一次 Debug Stage 计数')
    p.add_argument('--shared', action='store_true', help='读取 Shared Linux 注册数、端点可见性与 View/Surface 像素尺寸')
    args = p.parse_args()
    adb = Adb.connect(serial=args.serial, wait_seconds=2)
    result = snapshot(adb, args.pid, args.stage, args.shared)
    result['hostUnixTimeEnd'] = time.time()
    with args.output.open('x', encoding='utf-8') as out:
        json.dump(result, out, ensure_ascii=False, indent=2)
        out.write('\n')


if __name__ == '__main__':
    main()
