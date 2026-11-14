"""Compile only published Wine descriptors; no payload, production or download during APK assembly."""
import json
from pathlib import Path
from urllib.parse import urlsplit

from contract import load_recipe
from environment_version import version_key, patch_version
from lib.artifact import validate


def compile_wine_manifest(root):
    root = Path(root)
    selection = json.loads((root / 'versions/wine-patches.json').read_text())
    if (selection['schemaVersion'] != 1 or selection['capability'] != 'wine' or selection['baselineVersion'] != '260815'
            or selection['versionFile'] != 'etc/spatialdesktop/.environment-version'):
        raise ValueError('Invalid Wine capability selection')
    known, selected = selection['knownVersions'], selection['selectedPatches']
    if (not 1 <= len(known) <= 128 or not 1 <= len(selected) <= 128 or selection['baselineVersion'] not in known
            or known != sorted(set(known), key=version_key) or selection['targetVersion'] not in known):
        raise ValueError('Invalid Wine versions')
    versions = [patch_version(i) for i in selected]
    if any(not i.startswith('wine-') for i in selected) or versions != sorted(set(versions), key=version_key):
        raise ValueError('Wine patches require distinct ordered wine- identities')
    rows = []
    for identity in selected:
        directory = root / 'environment-patches' / identity
        meta, plan, progress = load_recipe(directory)
        artifact = json.loads((directory / 'artifact.json').read_text())
        validate(artifact, verify_patch=True)
        version = patch_version(identity)
        if (artifact.get('id') != identity or artifact.get('version') != version or plan['executor'] != 'local-script-v1'
                or version not in known or artifact.get('format') not in ('tar', 'tar.gz', 'tar.zst')
                or type(artifact.get('entryCount')) is not int or not 1 <= artifact['entryCount'] <= 1_000_000
                or any(type(artifact.get(k)) is not int or not 0 < artifact[k] <= 64*1024**3
                       for k in ('totalBytes', 'installationBytes'))):
            raise ValueError('Invalid published Wine patch identity or bounds')
        for part in artifact['parts']:
            for url in part['urls']:
                parsed = urlsplit(url)
                if parsed.hostname != 'gitcode.com' or parsed.query or '/releases/download/patches-' + identity + '/' not in parsed.path:
                    raise ValueError('Wine requires fixed named GitCode release URLs')
        rows.append(dict(metadata=meta, artifact=artifact, installPlan=plan, progress=progress))
    for source in known:
        if version_key(source) >= version_key(selection['targetVersion']):
            continue
        current = source
        for row in rows:
            meta = row['metadata']
            if version_key(meta['version']) > version_key(current):
                if current not in meta['supportedSourceVersions']:
                    raise ValueError('Unsupported Wine update path')
                current = meta['version']
        if current != selection['targetVersion']:
            raise ValueError('Wine target is unreachable')
    from prepare import write
    output = root / 'SpatialStudio/app/environment-patch-asset/wine-patches'
    write(output / 'downloads.json', dict(schemaVersion=1, selection=selection, patches=rows))
    write(output / 'progress-plan.json', dict(schemaVersion=1, patches=[dict(id=r['metadata']['id'], steps=r['progress']['steps']) for r in rows]))
