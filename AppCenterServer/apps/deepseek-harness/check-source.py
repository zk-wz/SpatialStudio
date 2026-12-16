#!/usr/bin/env python3
"""Check the pinned official desktop sources before and after applying the Linux patch."""
import argparse
import json
from pathlib import Path
import subprocess

p = argparse.ArgumentParser()
p.add_argument('source', type=Path)
p.add_argument('--patch', type=Path, required=True)
a = p.parse_args()
assert json.loads((a.source / 'package.json').read_text())['version'] == (
    '0.3.0-rc.2' if a.patch.name in ('linux-desktop-rc2.patch', 'linux-desktop-rc2-r2.patch') else '0.2.1-alpha.3')
assert 'sandbox: true' in (a.source / 'apps/desktop/src/main.ts').read_text()
assert 'nodeIntegration: false' in (a.source / 'apps/desktop/src/main.ts').read_text()
forward = subprocess.run(['git', '-C', str(a.source), 'apply', '--check', str(a.patch.resolve())], capture_output=True)
reverse = subprocess.run(['git', '-C', str(a.source), 'apply', '--reverse', '--check', str(a.patch.resolve())], capture_output=True)
if forward.returncode and reverse.returncode:
    raise ValueError('官方源码或Linux补丁漂移')
print('官方版本、图形保护与精确补丁检查通过')
