#!/usr/bin/env python3
"""分别管理只发目录的服务和本地 HTTPS 文件进程；生产只启动 catalog。"""
import argparse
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
                        print(role + ': ' + response.read().decode())
            else:
                with urllib.request.urlopen(url, timeout=2) as response:
                    print(role + ': ' + response.read().decode())
            return
        except OSError:
            if child is not None and child.poll() is not None:
                raise SystemExit(role + ' 启动失败；查看该进程 tmp 日志')
            if action in ('start', 'restart'): time.sleep(1)
    raise SystemExit(role + ' 未就绪；查看该进程 tmp 日志')


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('action', choices=['start', 'stop', 'status', 'restart'])
    p.add_argument('--role', choices=['catalog', 'files', 'all'], default='all')
    p.add_argument('--manifest', default='AppCenterServer/bootstrap/gitcode-app.json', help='缺包检查用公开清单；不要求包齐备')
    args = p.parse_args()
    cfg = local_config(create=args.action in ('start', 'restart'))
    roles = ['catalog', 'files'] if args.role == 'all' and 'appcenter_files' in cfg.data else [args.role if args.role != 'all' else 'catalog']
    if args.action in ('start', 'restart'):
        prepare(cfg, roles)
        warn_missing(cfg, args.manifest)
    for role in roles: manage(args.action, role, cfg)


if __name__ == '__main__': main()
