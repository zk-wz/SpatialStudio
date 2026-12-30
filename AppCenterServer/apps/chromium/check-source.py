#!/usr/bin/env python3
"""核对硬件解码和构建修正补丁的固定输入及正反适用性。"""
import argparse
from pathlib import Path
import subprocess
import sys

checks = {
    '0001-host-backed-cpu-video-decoder.patch': 'check-source.py',
    '0002-linux-decoder-sandbox-logging-include.patch': 'check-sandbox-fix.py',
}
parser = argparse.ArgumentParser()
parser.add_argument('source', type=Path)
parser.add_argument('--patch', type=Path, required=True)
args = parser.parse_args()
if args.patch.name not in checks:
    raise SystemExit('未知源码补丁')
check = Path(__file__).parent / 'patches' / checks[args.patch.name]
applied = subprocess.run(['git', '-C', args.source, 'apply', '--reverse', '--check', args.patch.resolve()],
                         capture_output=True).returncode == 0
subprocess.run([sys.executable, check, '--source', args.source, *(['--applied'] if applied else [])], check=True)
