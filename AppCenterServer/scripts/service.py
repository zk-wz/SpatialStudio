#!/usr/bin/env python3
"""管理项目内本地只读服务；连接真机时另用 device.py 建立 USB reverse。"""
import argparse
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import time
import urllib.request
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.project_config import load_config

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('action',choices=['start','stop','status']);args=p.parse_args()
    cfg=load_config().data['appcenter'];state=ROOT/'tmp/appcenter-service';state.mkdir(exist_ok=True)
    pidfile=state/'pid.json';pid=json.loads(pidfile.read_text())['pid'] if pidfile.exists() else None
    alive=False
    if pid:
        try: alive='AppCenterServer/server/service.py' in Path(f'/proc/{pid}/cmdline').read_bytes().decode().replace('\x00',' ')
        except OSError: pass
    if args.action=='stop':
        if alive: os.kill(pid,signal.SIGTERM)
        if pidfile.exists(): pidfile.unlink()
        print('已停止');return
    if args.action=='start' and not alive:
        with (state/'service.log').open('ab') as log:
            child=subprocess.Popen([sys.executable,str(ROOT/'AppCenterServer/server/service.py')],cwd=ROOT,stdin=subprocess.DEVNULL,stdout=log,stderr=log,start_new_session=True)
        pidfile.write_text(json.dumps(dict(pid=child.pid)))
    for attempt in range(45 if args.action=='start' else 1):
        try:
            with urllib.request.urlopen(f"http://{cfg['listen_host']}:{cfg['port']}/healthz",timeout=2) as response:
                print(response.read().decode().strip());return
        except OSError:
            if args.action=='start': time.sleep(1)
    raise SystemExit('服务未就绪；查看 tmp/appcenter-service/service.log')

if __name__=='__main__': main()
