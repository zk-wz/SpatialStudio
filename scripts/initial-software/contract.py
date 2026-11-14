"""Shared recipe admission for patch production and APK descriptor compilation."""
import json
from pathlib import Path
import re
import subprocess

from environment_version import version_key, patch_version

PRESERVE = {'user-home', 'user-configuration', 'user-application-data', 'unmanaged-packages'}
INITIAL_STEPS = ['overlay', 'configuration', 'session', 'inspect', 'repository', 'keyring-init',
                 'keyring-populate', 'trust', 'applications', 'gpu-inspect', 'gpu-runtime',
                 'gpu-files', 'tools', 'credentials', 'catalog']


def initial_steps(targets):
    if (not isinstance(targets, list) or not targets or len(targets) != len(set(targets)) or
            any(not isinstance(name, str) or not re.fullmatch('[a-z][a-z0-9-]{0,38}', name) for name in targets)):
        raise ValueError('Invalid initial package targets')
    return (INITIAL_STEPS[:8] + ['protection-bootstrap'] +
            [step + name for name in targets for step in ('install-', 'protect-')] +
            ['gpu-inspect', 'gpu-runtime', 'gpu-files', 'tools', 'credentials', 'upgrade-exclusions', 'catalog'])


def load_recipe(directory):
    directory = Path(directory)
    identity = directory.name
    version = patch_version(identity)
    wine = identity.startswith('wine-')
    documents = [json.loads((directory / name).read_text(encoding='utf-8'))
                 for name in ('patch.json', 'install-plan.json', 'progress.json')]
    meta, plan, progress = documents
    for name, document in zip(('patch.json', 'install-plan.json', 'progress.json'), documents):
        if type(document.get('schemaVersion')) is not int or document['schemaVersion'] != 1:
            raise ValueError(f'{identity}/{name}: unsupported schema')
    for document in (meta, plan):
        if document.get('id') != identity or document.get('version') != version:
            raise ValueError(f'{identity}: recipe/plan identity mismatch')
    if meta.get('artifactFormat') != 'verified-ustar-download':
        raise ValueError(f'{identity}: unsupported artifact format')
    for key in ('supportedSourceVersions', 'supersedesVersions'):
        values = meta.get(key)
        if not isinstance(values, list) or len(values) != len(set(values)):
            raise ValueError(f'{identity}: invalid {key}')
        if any(version_key(value) >= version_key(version) for value in values):
            raise ValueError(f'{identity}: source versions must precede target')
    if not meta['supportedSourceVersions']:
        raise ValueError(f'{identity}: missing supported source')
    migration = meta.get('existingEnvironmentMigration')
    if type(migration) is not bool or plan.get('existingEnvironmentMigration') is not migration:
        raise ValueError(f'{identity}: migration policy differs between metadata and plan')
    preserve = plan.get('preserve')
    if (plan.get('networkAtRuntime') is not False or not isinstance(preserve, list)
            or not PRESERVE.issubset(preserve)):
        raise ValueError(f'{identity}: offline execution and preservation rules are required')
    steps = progress.get('steps')
    if not isinstance(steps, list) or not 2 <= len(steps) <= 128:
        raise ValueError(f'{identity}: missing progress steps')
    ids = [step.get('id') for step in steps]
    if (any(not isinstance(key, str) or not re.fullmatch('[a-z][a-z0-9-]{0,47}', key) for key in ids)
            or len(set(ids)) != len(ids) or ids[-1] != 'catalog'):
        raise ValueError(f'{identity}: invalid progress identities or final catalog step')
    for step in steps:
        if any(not isinstance(step.get(key), str) or not step[key].strip() or len(step[key]) > 96
               for key in ('zh', 'en')):
            raise ValueError(f'{identity}: missing bilingual progress title')
    operations = plan.get('operations')
    if not isinstance(operations, list) or not operations:
        raise ValueError(f'{identity}: missing operations')
    for operation in operations:
        if any(not isinstance(operation.get(key), str) or not operation[key].strip()
               for key in ('component', 'action')):
            raise ValueError(f'{identity}: incomplete operation')
    effects = meta.get('effects')
    if not isinstance(effects, list) or not effects or len(effects) != len(set(effects)):
        raise ValueError(f'{identity}: invalid effects')
    components = [operation['component'] for operation in operations]
    if set(components) != set(effects):
        raise ValueError(f'{identity}: effects differ from installation operations')
    executor = plan.get('executor')
    if executor == 'offline-initialization':
        if 'initialTargets' in plan:
            modes = plan.get('sourceModes', {})
            if (not migration or set(modes) != set(meta['supportedSourceVersions']) or
                    modes.get('260815') != 'initialize' or
                    any(mode != ('initialize' if source == '260815' else 'protect-installed')
                        for source, mode in modes.items()) or
                    ids != initial_steps(plan['initialTargets'])):
                raise ValueError(f'{identity}: invalid combined environment paths or progress')
        elif migration or meta['supportedSourceVersions'] != ['260815'] or ids != INITIAL_STEPS:
            raise ValueError(f'{identity}: initial executor requires the fixed baseline and all host stages')
    elif executor == 'local-script-v1':
        if not migration or (not wine and '260815' in meta['supportedSourceVersions']) or components != ids[:-1]:
            raise ValueError(f'{identity}: script operations must match ordered progress steps before catalog')
        if type(meta.get('installationBytes')) is not int or not 0 < meta['installationBytes'] <= 64 * 1024**3:
            raise ValueError(f'{identity}: missing installation space budget')
        for name in ('apply.sh', 'verify.sh'):
            path = directory / name
            if not path.is_file() or path.is_symlink():
                raise ValueError(f'{identity}: missing regular {name}')
            subprocess.run(['bash', '-n', str(path)], check=True)
    else:
        raise ValueError(f'{identity}: unsupported executor')
    return meta, plan, progress
