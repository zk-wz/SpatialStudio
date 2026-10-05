#!/usr/bin/env python3
"""只在选定 ADB 真机上配置本地应用中心 USB reverse，不安装或卸载应用。"""
from pathlib import Path
from urllib.parse import urlsplit
import sys
ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0,str(ROOT/'scripts'))
from lib.device_common import Adb
from lib.project_config import load_config
adb=Adb.connect()
if adb.serial.startswith('emulator-'): raise SystemExit('此入口拒绝模拟器')
cfg=load_config()
ports=[]
for section in ('appcenter', 'appcenter_files'):
    if section in cfg.data and urlsplit(cfg.get(section+'.device_base_url')).hostname == '127.0.0.1':
        ports.append(cfg.get(section+'.port'))
for port in ports: adb.command(['reverse',f'tcp:{port}',f'tcp:{port}'])
print('真机 USB 反向端口已建立；断开 USB/adb 后请重跑本入口')
