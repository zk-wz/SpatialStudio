#!/usr/bin/env python3
"""Stage the shared install/protect executor into a locally prepared complete environment payload."""
import argparse
import json
from pathlib import Path
import shutil

from prepare import ROOT, produce, read, write
from contract import load_recipe


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--version', required=True)
    parser.add_argument('--payload', type=Path)
    parser.add_argument('--output', type=Path)
    args = parser.parse_args()
    recipe = ROOT / 'environment-patches' / args.version
    meta, plan, _ = load_recipe(recipe)
    payload = args.payload or recipe / 'workspace/output/payload'
    if not payload.is_dir():
        raise ValueError('Prepare the complete initial environment payload before building')
    if not payload.resolve().is_relative_to(ROOT):
        raise ValueError('Payload must remain inside the project')
    runtime = payload / 'managed-upgrades'
    runtime.mkdir(exist_ok=True)
    for name in ('apply.sh', 'verify.sh', 'protected-packages.json'):
        shutil.copyfile(recipe / name, runtime / name)
    shutil.copyfile(ROOT / 'scripts/initial-software/protect-upgrades.py', runtime / 'protect.py')
    steps = {'protection-bootstrap': ['foot', 'foot-terminfo', 'glycin', 'pacman'],
             **{'protect-' + name: [name] for name in plan['initialTargets']},
             'upgrade-exclusions': None}
    policy = read(recipe / 'protected-packages.json')
    allowed = set(policy['applicationPackages'] + policy['runtimePackages'] + policy['platformPackages'])
    if any(not set(packages).issubset(allowed) for packages in steps.values() if packages is not None):
        raise ValueError('Declared installation protection is missing from managed package policy')
    write(runtime / 'contract.json', dict(schemaVersion=1, version=args.version,
        sources=meta['supportedSourceVersions'], stepPackages=steps))
    output = args.output or recipe / 'workspace/final'
    produce(args.version, payload, output)
    descriptor = read(output / 'artifact-local.json')
    write(recipe / 'validation/coverage.json', dict(schemaVersion=1,
        artifactSha256=descriptor['sha256'], sourceVersions=meta['supportedSourceVersions'],
        result='pending', scope='Debug construction and static validation only; device coverage is not executed'))


if __name__ == '__main__':
    main()
