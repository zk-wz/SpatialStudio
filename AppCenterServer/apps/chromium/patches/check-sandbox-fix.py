#!/usr/bin/env python3
"""Check the fixed upstream logging-include build repair."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument('--source', type=Path, required=True)
parser.add_argument('--applied', action='store_true')
args = parser.parse_args()
root = Path(__file__).resolve().parent
lock = json.loads((root / 'sandbox-build-fix-lock.json').read_text())
patch = root / lock['patch']
assert hashlib.sha256(patch.read_bytes()).hexdigest() == lock['patchSha256']
expected = lock['patchedSha256'] if args.applied else lock['sourceSha256']
assert hashlib.sha256((args.source / lock['source']).read_bytes()).hexdigest() == expected
command = ['git', 'apply', '--check']
if args.applied:
    command.append('--reverse')
subprocess.run(command + [str(patch)], cwd=args.source, check=True)
print('sandbox logging fix source / patch / git apply: PASS')
