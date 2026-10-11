#!/usr/bin/env python3
"""供给工具入口：分别核对四层补丁的固定输入及正反适用性。"""
import argparse,subprocess,sys
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('source',type=Path);p.add_argument('--patch',type=Path,required=True);a=p.parse_args();root=Path(__file__).parent/'patches'
commands={'0001-host-backed-cpu-video-decoder.patch':['check-source.py'], '0002-linux-decoder-sandbox-logging-include.patch':['check-sandbox-fix.py'], '0003-software-video-render-trace.patch':['check-render-patches.py','--patch','trace'], '0004-software-opaque-texture-prescale.patch':['check-render-patches.py','--patch','prescale']}
if a.patch.name not in commands:raise SystemExit('未知源码补丁')
row=commands[a.patch.name];applied=subprocess.run(['git','-C',str(a.source),'apply','--reverse','--check',str(a.patch.resolve())],capture_output=True).returncode==0
subprocess.run([sys.executable,str(root/row[0]),'--source',str(a.source),*row[1:],*(['--applied']if applied else [])],check=True)
