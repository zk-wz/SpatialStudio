#!/usr/bin/env python3
"""Validate pinned trace/prescale patch bytes and real apply preconditions."""
import argparse
import hashlib
import json
import subprocess
from pathlib import Path

HERE = Path(__file__).resolve().parent
parser = argparse.ArgumentParser()
parser.add_argument('--source', type=Path, required=True)
parser.add_argument('--patch', choices=['trace', 'prescale'], required=True)
parser.add_argument('--applied', action='store_true')
args = parser.parse_args()
source = args.source.resolve()
lock = json.loads((HERE / ('render-trace-lock.json' if args.patch == 'trace' else 'prescale-lock.json')).read_text())
patch = HERE / lock['patchFile']
assert hashlib.sha256(patch.read_bytes()).hexdigest() == lock['patchSha256']
if args.patch == 'trace':
    expected = {lock['sourceFile']: lock['appliedSha256'] if args.applied else lock['sourceSha256']}
else:
    expected = lock['appliedSourceFiles'] if args.applied else lock['sourceFiles']
for name, digest in expected.items():
    assert hashlib.sha256((source / name).read_bytes()).hexdigest() == digest, name
command = ['git', 'apply', '--check']
if args.applied:
    command.append('--reverse')
subprocess.run(command + [str(patch)], cwd=source, check=True)
print('Pinned rendering patch / source / git apply: PASS; runtime unverified')
