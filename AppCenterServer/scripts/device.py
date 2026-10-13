#!/usr/bin/env python3
"""只在选定 ADB 真机上配置本地应用中心 USB reverse，不安装或卸载应用。"""
from pathlib import Path
from urllib.parse import urlsplit
import subprocess
import json
import sys
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.device_common import Adb
from lib.project_config import load_config
adb=Adb.connect()
if adb.serial.startswith('emulator-'): raise SystemExit('此入口拒绝模拟器')
cfg=load_config()
relay_ports = {}
if cfg.get('adb.mode') == 'windows' and 'loopback_relay_executable' in cfg.data.get('windows', {}).get('network', {}):
    subprocess.run([sys.executable,str(ROOT/'AppCenterServer/scripts/windows-loopback.py'),'start'],check=True)
    relay = json.loads((ROOT/'tmp/appcenter-windows-relay/state.json').read_text())
    relay_ports = dict(zip(relay['configuration']['ports'],relay['ports']))
ports=[]
for section in ('appcenter', 'appcenter_files'):
    if section in cfg.data and urlsplit(cfg.get(section+'.device_base_url')).hostname == '127.0.0.1':
        port = urlsplit(cfg.get(section+'.device_base_url')).port
        ports.append((port or (443 if section == 'appcenter_files' else 80),cfg.get(section+'.port')))
existing = {parts[-2]:parts[-1] for line in adb.command(['reverse','--list']).stdout.splitlines() if len(parts := line.split()) >= 3}
for device_port, host_port in ports:
    destination = f'tcp:{relay_ports.get(host_port,host_port)}'
    source = f'tcp:{device_port}'
    if source in existing and existing[source] != destination:
        adb.command(['reverse','--remove',source])
    if existing.get(source) != destination:
        adb.command(['reverse',source,destination])
print('真机 USB 反向端口已建立；断开 USB/adb 后请重跑本入口')
