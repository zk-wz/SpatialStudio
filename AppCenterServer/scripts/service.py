#!/usr/bin/env python3
"""分别管理只发目录的服务和本地 HTTPS 文件进程；生产只启动 catalog。"""
import argparse
import fcntl
import json
import os
from pathlib import Path
import signal
import ssl
import socket
import subprocess
import sys
import time
import urllib.request
from urllib.parse import urlsplit
ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from local_setup import local_config, prepare, warn_missing


def device_watch(action, role='all'):
    """Manage only this project's single USB recovery worker."""
    state = ROOT/'tmp/appcenter-device'
    state.mkdir(parents=True, exist_ok=True)
    with (state/'manager.lock').open('w') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        _device_watch(action, role)


def _device_watch(action, role):
    state = ROOT/'tmp/appcenter-device'
    state.mkdir(parents=True, exist_ok=True)
    receipt = state/'pid.json'
    old = json.loads(receipt.read_text()) if receipt.exists() else None
    script = str(ROOT/'AppCenterServer/scripts/device.py')
    alive = False
    if old:
        try:
            command = Path('/proc/'+str(old['pid'])+'/cmdline').read_bytes().split(b'\0')
            alive = script.encode() in command and b'--watch' in command
        except OSError: pass
    if alive and action == 'start' and old['role'] != role:
        role = 'all'
    if alive and (action == 'stop' or old['role'] != role):
        os.kill(old['pid'], signal.SIGTERM)
        for _ in range(600):
            try:
                command = Path('/proc/'+str(old['pid'])+'/cmdline').read_bytes().split(b'\0')
                if script.encode() not in command: break
            except OSError: break
            time.sleep(0.1)
        else: raise SystemExit('USB守护仍在收尾，不重复启动')
        alive = False
    if not alive: receipt.unlink(missing_ok=True)
    if action == 'stop': return
    if not alive:
        with (state/'watch.log').open('ab') as log:
            child = subprocess.Popen([sys.executable, script, '--watch', '--role', role], cwd=ROOT,
                                     stdin=subprocess.DEVNULL, stdout=log, stderr=log, start_new_session=True)
        receipt.write_text(json.dumps(dict(pid=child.pid, role=role)))
        time.sleep(0.2)
        if child.poll() is not None: raise SystemExit('USB守护启动失败；查看tmp/appcenter-device/watch.log')
    print('USB链路自动恢复守护已运行', flush=True)


def host_running(role):
    state = 'tmp/appcenter-files' if role == 'files' else 'tmp/appcenter-service'
    receipt = ROOT/state/'pid.json'
    if not receipt.exists(): return False
    script = 'AppCenterServer/local_files/service.py' if role == 'files' else 'AppCenterServer/server/service.py'
    try:
        pid = json.loads(receipt.read_text())['pid']
        return script in Path('/proc/'+str(pid)+'/cmdline').read_bytes().decode()
    except OSError: return False


def manage(action, role, config):
    section = 'appcenter' if role == 'catalog' else 'appcenter_files'
    cfg = config.data[section]
    script = 'AppCenterServer/server/service.py' if role == 'catalog' else 'AppCenterServer/local_files/service.py'
    state = ROOT / ('tmp/appcenter-service' if role == 'catalog' else 'tmp/appcenter-files')
    state.mkdir(parents=True, exist_ok=True)
    pidfile = state / 'pid.json'
    pid = json.loads(pidfile.read_text())['pid'] if pidfile.exists() else None
    alive = False
    if pid:
        try: alive = script in Path(f'/proc/{pid}/cmdline').read_bytes().decode().replace('\x00', ' ')
        except OSError: pass
    if action in ('stop', 'restart'):
        if alive:
            os.kill(pid, signal.SIGTERM)
            for _ in range(40):
                try:
                    if script not in Path(f'/proc/{pid}/cmdline').read_bytes().decode().replace('\x00', ' '): break
                except OSError: break
                time.sleep(0.1)
            else: raise SystemExit('本项目进程未停止，不移除PID记录')
        if pidfile.exists(): pidfile.unlink()
        if action == 'stop':
            print(role + ' 已停止')
            return
        alive = False
    if action in ('start', 'restart') and not alive:
        with (state / 'service.log').open('ab') as log:
            child = subprocess.Popen([sys.executable, str(ROOT / script)], cwd=ROOT, stdin=subprocess.DEVNULL,
                                     stdout=log, stderr=log, start_new_session=True)
        pidfile.write_text(json.dumps(dict(pid=child.pid)))
    else:
        child = None
    local_host = '127.0.0.1' if cfg['listen_host'] == '0.0.0.0' else cfg['listen_host']
    url = f"http://{local_host}:{cfg['port']}/healthz"
    for _ in range(45 if action in ('start', 'restart') else 1):
        try:
            if role == 'files':
                host = urlsplit(cfg['device_base_url']).hostname
                context = ssl.create_default_context(cafile=str(config.path_value('appcenter_files.tls_certificate')))
                with socket.create_connection((local_host, cfg['port']), timeout=2) as connection:
                    with context.wrap_socket(connection, server_hostname=host) as tls:
                        tls.sendall(('GET /healthz HTTP/1.0\r\nHost: '+host+'\r\n\r\n').encode())
                        import http.client
                        response = http.client.HTTPResponse(tls)
                        response.begin()
                        if response.status != 200: raise OSError('HTTPS health status')
                        print('host '+role + ': ' + response.read().decode(), flush=True)
            else:
                with urllib.request.urlopen(url, timeout=2) as response:
                    print('host '+role + ': ' + response.read().decode(), flush=True)
            return
        except OSError:
            if child is not None and child.poll() is not None:
                raise SystemExit(role + ' 启动失败；查看该进程 tmp 日志')
            if action in ('start', 'restart'): time.sleep(1)
    raise SystemExit(role + ' 未就绪；查看该进程 tmp 日志')


def main():
    p = argparse.ArgumentParser(description=__doc__, epilog='为头显启动或恢复本地应用中心，直接使用 start。')
    p.add_argument('action', choices=['start', 'stop', 'status', 'restart'])
    p.add_argument('--role', choices=['catalog', 'files', 'all'], default='all')
    p.add_argument('--manifest', default='AppCenterServer/bootstrap/gitcode-app.json', help='缺包检查用公开清单；不要求包齐备')
    p.add_argument('--host-only', action='store_true', help='仅管理主机服务，不检查设备或启动USB恢复守护')
    args = p.parse_args()
    cfg = local_config(create=args.action in ('start', 'restart'))
    roles = ['catalog', 'files'] if args.role == 'all' and 'appcenter_files' in cfg.data else [args.role if args.role != 'all' else 'catalog']
    if args.action in ('stop', 'restart'): device_watch('stop')
    if args.action in ('start', 'restart'):
        prepare(cfg, roles)
    if args.action in ('start', 'restart', 'status'):
        warn_missing(cfg, args.manifest)
    for role in roles: manage(args.action, role, cfg)
    if args.action == 'stop':
        if args.role != 'all' and not args.host_only:
            other = 'files' if args.role == 'catalog' else 'catalog'
            section = 'appcenter_files' if other == 'files' else 'appcenter'
            if section in cfg.data and host_running(other):
                from device import needs_usb
                if needs_usb(cfg, other): device_watch('start', other)
        return
    if args.host_only: return
    from device import needs_usb
    if not needs_usb(cfg, args.role): return
    command = [sys.executable, str(ROOT/'AppCenterServer/scripts/device.py'), '--role', args.role]
    if args.action == 'status': command += ['--check-only', '--health-only']
    result = subprocess.run(command, cwd=ROOT, timeout=120)
    if args.action in ('start', 'restart'):
        watch_role = args.role
        if args.role != 'all':
            other = 'files' if args.role == 'catalog' else 'catalog'
            if host_running(other) and needs_usb(cfg, other): watch_role = 'all'
        device_watch('start', watch_role)
    if result.returncode:
        raise SystemExit('device_ready=false；主机进程可能已运行，但头显访问未通过；USB守护会在设备恢复后自动重试' if args.action in ('start', 'restart') else 'device_ready=false；请运行service.py start修复')


if __name__ == '__main__': main()
