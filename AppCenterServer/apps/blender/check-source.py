#!/usr/bin/env python3
"""Reject drift before and after the build-only cross compilation patch."""
import argparse
import json
from pathlib import Path
import subprocess

p = argparse.ArgumentParser()
p.add_argument('source', type=Path)
p.add_argument('--patch', required=True)
args = p.parse_args()
checks = json.loads((Path(__file__).parent / 'locks/patch-checks.json').read_text())
if any(not (args.source / name).is_file() for name in checks['files']):
    raise SystemExit('Blender cross-build source missing')
patch = (Path(__file__).parent / args.patch).resolve()
before = subprocess.run(['git', 'apply', '--check', str(patch)], cwd=args.source, capture_output=True)
after = subprocess.run(['git', 'apply', '--reverse', '--check', str(patch)], cwd=args.source, capture_output=True)
if before.returncode and after.returncode:
    raise SystemExit('Blender cross-build source drift')
print('Blender cross-build patch:', 'before' if before.returncode == 0 else 'after')
