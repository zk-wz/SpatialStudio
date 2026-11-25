#!/usr/bin/env python3
"""Create the new initial payload from preserved local component inputs."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[2]
PATCH = ROOT / 'environment-patches/261125'
BASE = ROOT / 'environment-patches/261105/workspace/output/payload'
MESA = ROOT / 'environment-patches/261115/workspace/output/payload'
FIREFOX = ROOT / 'AppCenterServer/apps/firefox/workspace/157.0.1-5/output/firefox-157.0.1-5-aarch64.pkg.tar.xz'


def write(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n')


def main():
    payload = PATCH / 'workspace/output/payload'
    if payload.exists():
        raise ValueError('Initial payload already exists; use a new workspace for preparation')
    shutil.copytree(BASE, payload, copy_function=os.link)
    for name in ('gpu-mesa.tar.zst', 'gpu-provision.json'):
        target = payload / name
        target.unlink(missing_ok=True)
        os.link(MESA / name, target)
    for name in ('apply.sh', 'verify.sh', 'protected-packages.json', 'protect.py', 'contract.json'):
        (payload / 'managed-upgrades' / name).unlink(missing_ok=True)
    repo = payload / 'initial-apps/repo'
    manifest = repo.parent / 'manifest.json'
    data = json.loads(manifest.read_text())
    manifest.unlink()
    for name in ('firefox-157.0.1-4-aarch64.pkg.tar.xz', 'firefox-157.0.1-4-aarch64.pkg.tar.xz.sig', 'spatial.db.sig'):
        (repo / name).unlink(missing_ok=True)
    os.link(FIREFOX, repo / FIREFOX.name)
    shutil.copyfile(repo / 'spatial.db', repo / 'spatial.db.tar.gz')
    (repo / 'spatial.db').unlink()
    subprocess.run([str(ROOT / 'scripts/run-arch-linux.sh'), 'AppCenterServer/apps/tools/update-bundle-db.sh',
                    str(repo.relative_to(ROOT)), FIREFOX.name], cwd=ROOT, check=True)
    for path in repo.iterdir():
        if path.name != 'spatial.db' and not path.name.endswith(('.pkg.tar.xz', '.pkg.tar.zst', '.sig')):
            path.unlink()
    for row in data['apps']:
        if row['packageName'] == 'firefox':
            row['version'] = '157.0.1-5'
    for row in data['packages']:
        if row['name'] == 'firefox':
            row.update(version='157.0.1-5', filename=FIREFOX.name)
    data.update(releaseId='guest-identity-261125', revision='initial-apps-v2')
    data['files'] = [dict(filename=p.name, size=p.stat().st_size, sha256=hashlib.file_digest(p.open('rb'), 'sha256').hexdigest())
                     for p in sorted(repo.iterdir())]
    write(manifest, data)


if __name__ == '__main__':
    main()
