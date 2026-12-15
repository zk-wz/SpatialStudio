#!/usr/bin/env python3
"""Fetch only pinned upstream build inputs into the project tool directory."""
import json
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / 'tools/gpu-replay/source'
LOCK = json.loads((ROOT / 'scripts/gpu-replay/inputs.json').read_text())


def verify_tree(path, commit):
    def git(*args):
        return subprocess.check_output(['git', '-C', str(path), *args], text=True).strip()

    if git('rev-parse', 'HEAD') != commit:
        raise RuntimeError(f'Unexpected revision in {path}; refusing to change the checkout')
    if git('status', '--porcelain', '--ignored', '--ignore-submodules=none'):
        raise RuntimeError(f'Modified or extra upstream files in {path}')


def verify():
    verify_tree(SOURCE, LOCK['commit'])
    for path, commit in LOCK['submodules'].items():
        verify_tree(SOURCE / path, commit)


if __name__ == '__main__':
    if not SOURCE.exists():
        subprocess.run(['git', 'clone', '--depth', '1', '--branch', LOCK['tag'], LOCK['repository'], str(SOURCE)], check=True)
    verify_tree(SOURCE, LOCK['commit'])
    subprocess.run(['git', '-C', str(SOURCE), 'submodule', 'update', '--init', '--depth', '1', *LOCK['submodules']], check=True)
    verify()
    print('GPU_REPLAY_INPUTS_OK')
