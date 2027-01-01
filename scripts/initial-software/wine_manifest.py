"""Compile Wine descriptors without fetching or bundling the runtime."""
import json
from pathlib import Path
from urllib.parse import urlsplit

from contract import load_recipe
from environment_version import version_key, patch_version
from lib.artifact import validate


def published_artifact(directory):
    artifact = json.loads((directory / 'artifact.json').read_text())
    validate(artifact, verify_patch=True)
    for part in artifact['parts']:
        for url in part['urls']:
            parsed = urlsplit(url)
            if parsed.hostname != 'gitcode.com' or parsed.query or '/releases/download/patches-' + directory.name + '/' not in parsed.path:
                raise ValueError('Wine requires fixed named GitCode release URLs')
    return artifact


def development_artifact(directory, origin):
    # The producer has already created the complete, single-volume tar.
    artifact = json.loads((directory / 'workspace/final/artifact-local.json').read_text())
    name = f"wine-environment-patch-{artifact['version']}.tar"
    part = dict(index=1, offset=0, fileName=name, size=artifact['size'], sha256=artifact['sha256'],
                urls=[f'{origin}/patches/{directory.name}/{name}'])
    artifact.update(schemaVersion=1, fileName=name, parts=[part])
    return validate(artifact, verify_patch=True)


def wine_manifest(root, *, debug_assets=None, origin=None):
    root = Path(root)
    selection = json.loads((root / 'versions/wine-patches.json').read_text())
    if debug_assets is not None:
        selection['localWine'] = True
        identity = selection['developmentPatch']
        version = patch_version(identity)
        selection.update(targetVersion=version, selectedPatches=[identity],
                         knownVersions=sorted(set(selection['knownVersions']) | {version}, key=version_key))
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
        artifact = development_artifact(directory, origin) if debug_assets is not None else published_artifact(directory)
        version = patch_version(identity)
        if (artifact.get('id') != identity or artifact.get('version') != version or plan['executor'] != 'local-script-v1'
                or version not in known or artifact.get('format') not in ('tar', 'tar.gz', 'tar.zst')
                or type(artifact.get('entryCount')) is not int or not 1 <= artifact['entryCount'] <= 1_000_000
                or any(type(artifact.get(k)) is not int or not 0 < artifact[k] <= 64*1024**3
                       for k in ('totalBytes', 'installationBytes'))):
            raise ValueError('Invalid Wine patch identity or bounds')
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
    return dict(schemaVersion=1, selection=selection, patches=rows)


def compile_wine_manifest(root, *, debug_assets=None, origin=None):
    from prepare import write
    document = wine_manifest(root, debug_assets=debug_assets, origin=origin)
    rows = document['patches']
    output = (debug_assets if debug_assets is not None else root / 'SpatialStudio/app/environment-patch-asset') / 'wine-patches'
    write(output / 'downloads.json', document)
    write(output / 'progress-plan.json', dict(schemaVersion=1, patches=[dict(id=r['metadata']['id'], steps=r['progress']['steps']) for r in rows]))
