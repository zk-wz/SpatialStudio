#!/usr/bin/env python3
"""Windows adb 回环到 WSL 服务的本地开发转发；不修改防火墙或 TLS。"""
import argparse
import ipaddress
import json
import os
import shutil
from pathlib import Path
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from lib.project_config import load_config


def route_address():
    ip = shutil.which('ip')
    if ip is None: raise RuntimeError('缺少ip工具，无法确定WSL地址')
    routes = json.loads(subprocess.check_output([ip, '-j', '-4', 'route', 'show', 'default'], text=True))
    gateway = next(row['gateway'] for row in routes if 'gateway' in row)
    route = json.loads(subprocess.check_output([ip, '-j', '-4', 'route', 'get', gateway], text=True))[0]
    return str(ipaddress.IPv4Address(route['prefsrc']))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['start', 'stop', 'status'])
    action = parser.parse_args().action
    cfg = load_config()
    executable = cfg.path_value('windows.network.loopback_relay_executable')
    control = cfg.get('windows.network.loopback_relay_control_port')
    source = Path(__file__).with_suffix('.c')
    state = ROOT / 'tmp/appcenter-windows-relay'
    state.mkdir(exist_ok=True)
    receipt = state / 'state.json'
    wanted = dict(address=route_address(), ports=[cfg.get(s+'.port') for s in ('appcenter', 'appcenter_files')],
                  control=control, sourceState=[source.stat().st_size, source.stat().st_mtime_ns, source.stat().st_ctime_ns])
    if len(set(wanted['ports']+[control])) != 3:
        raise ValueError('转发与控制端口必须互不相同')
    if any(cfg.get(s+'.listen_host') != '0.0.0.0' for s in ('appcenter', 'appcenter_files')):
        raise ValueError('Windows 转发要求 WSL 服务监听 0.0.0.0')
    old = json.loads(receipt.read_text()) if receipt.exists() else None
    alive = False
    if old:
        try: alive = str(executable) in Path('/proc/'+str(old['pid'])+'/cmdline').read_bytes().decode().replace('\0',' ')
        except OSError: pass
    if action == 'stop' or (action == 'start' and alive and old['configuration'] != wanted):
        if alive:
            subprocess.run([str(executable), '--stop', str(old['control'])], check=True)
            for _ in range(30):
                if not Path('/proc/'+str(old['pid'])).exists(): break
                time.sleep(.1)
        receipt.unlink(missing_ok=True)
        alive = False
        if action == 'stop': print('Windows 回环转发已停止'); return
    if action == 'status':
        if not alive: raise SystemExit('Windows 回环转发未运行')
        if old['configuration'] != wanted: raise SystemExit('Windows 回环转发配置或WSL地址已变化；需要重建')
        print('Windows 回环转发正在运行'); return
    if not alive:
        executable.parent.mkdir(parents=True, exist_ok=True)
        built = state / 'source-state.json'
        if not executable.exists() or not built.exists() or built.read_text() != json.dumps(wanted['sourceState']):
            env = os.environ.copy()
            env['ZIG_GLOBAL_CACHE_DIR'] = str(ROOT/'tools/zig-cache-global')
            env['ZIG_LOCAL_CACHE_DIR'] = str(ROOT/'tmp/appcenter-windows-relay/zig-cache')
            compiler = shutil.which('zig')
            if compiler is None:
                raise ValueError('缺少全局 Zig；请先运行 scripts/bootstrap-linux.sh')
            subprocess.run([compiler,'cc','-target','x86_64-windows-gnu','-O2',str(source),'-lws2_32','-o',str(executable)],env=env,check=True)
            built.write_text(json.dumps(wanted['sourceState']))
        log = state / 'relay.log'
        log.write_text('')
        with log.open('ab') as stream:
            child = subprocess.Popen([str(executable), wanted['address'], *map(str,wanted['ports']),str(control)],
                                     stdin=subprocess.DEVNULL,stdout=stream,stderr=stream,start_new_session=True,cwd=ROOT)
        for _ in range(50):
            if child.poll() is not None: raise RuntimeError('Windows 回环启动失败：'+log.read_text()[-200:])
            if 'Loopback relay ready' in log.read_text(): break
            time.sleep(.1)
        else: raise RuntimeError('Windows 回环转发未就绪')
        ports = list(map(int,log.read_text().strip().split()[-3:]))
        receipt.write_text(json.dumps(dict(pid=child.pid,configuration=wanted,ports=ports[:2],control=ports[2])))
    print('Windows 回环转发就绪；仅监听回环，不修改 TLS 字节或系统防火墙')


if __name__ == '__main__': main()
