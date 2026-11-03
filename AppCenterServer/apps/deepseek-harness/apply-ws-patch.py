#!/usr/bin/env python3
"""Apply the pinned ws empty-frame fix before sealing the production runtime."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess

BEFORE = 'd0791d30c3defd44dcabbddb879a901c757993fea2c00a7ffea01d53b23b4b77'
p = argparse.ArgumentParser()
p.add_argument('package', type=Path)
a = p.parse_args()
manifest = json.loads((a.package / 'package.json').read_text())
if manifest['name'] != 'ws' or manifest['version'] not in ('8.21.3', '8.22.0'):
    raise ValueError('WebSocket dependency version drift')
target = a.package / 'lib/sender.js'
if target.is_symlink() or hashlib.sha256(target.read_bytes()).hexdigest() != BEFORE:
    raise ValueError('WebSocket sender source drift')
patch = Path(__file__).resolve().parent / 'patches/ws-8.22.0-empty-frame.patch'
command = ['patch', '--batch', '--forward', '--fuzz=0', '-p1', '-i', str(patch)]
subprocess.run(command + ['--dry-run'], cwd=a.package, check=True)
subprocess.run(command, cwd=a.package, check=True)
subprocess.run(['patch', '--batch', '--reverse', '--fuzz=0', '-p1', '-i', str(patch), '--dry-run'], cwd=a.package, check=True)
print('ws ' + manifest['version'] + ' empty-frame patch verified')
