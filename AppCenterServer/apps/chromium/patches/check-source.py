#!/usr/bin/env python3
"""Check pinned source, payload, patch bytes and actual git apply preconditions."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess

HERE = Path(__file__).resolve().parent

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--source', type=Path, required=True)
    parser.add_argument('--applied', action='store_true')
    args = parser.parse_args()
    source = args.source.resolve()
    lock = json.loads((HERE / 'source-lock.json').read_text())
    patch = HERE / '0001-host-backed-cpu-video-decoder.patch'
    assert hashlib.sha256(patch.read_bytes()).hexdigest() == lock['patchSha256'], 'patch hash'
    for name, digest in lock['payloadFiles'].items():
        assert hashlib.sha256((HERE / 'payload' / name).read_bytes()).hexdigest() == digest, name
    expected = lock['sourceFiles'] if not args.applied else {**lock['appliedSourceFiles'], **lock['payloadFiles']}
    for name, digest in expected.items():
        assert hashlib.sha256((source / name).read_bytes()).hexdigest() == digest, name
    command = ['git', 'apply', '--check']
    if args.applied:
        command.append('--reverse')
    subprocess.run(command + [str(patch)], cwd=source, check=True)
    print('fixed Chromium source / payload / patch / git apply: PASS; compile and device unverified')

if __name__ == '__main__':
    main()
