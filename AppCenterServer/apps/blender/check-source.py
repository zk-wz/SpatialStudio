#!/usr/bin/env python3
"""Reject drift before and after the build-only cross compilation patch."""
import argparse
import hashlib
import json
from pathlib import Path

p = argparse.ArgumentParser()
p.add_argument('source', type=Path)
p.add_argument('--patch', required=True)
args = p.parse_args()
checks = json.loads((Path(__file__).parent / 'locks/patch-checks.json').read_text())
states = []
for name, hashes in checks.items():
    actual = hashlib.sha256((args.source / name).read_bytes()).hexdigest()
    states.append(next((state for state, value in hashes.items() if value == actual), None))
if len(set(states)) != 1 or states[0] is None:
    raise SystemExit('Blender cross-build source drift')
print('Blender cross-build patch:', states[0])
