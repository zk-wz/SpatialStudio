"""Append standard pacman exclusions using only the installed database and local config."""
import fnmatch
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import sys
import tempfile

LIMIT = 128 * 1024
EXCLUSIONS = Path('/etc/pacman.d/spatialstudio-ignore.conf')
CONFIGS = (Path('/etc/pacman.conf'), Path('/etc/spatialdesktop/appcenter-pacman.conf'))
INCLUDE = 'Include = /etc/pacman.d/spatialstudio-ignore.conf'


def read(path, optional=False):
    for parent in (path, *path.parents):
        if parent.is_symlink():
            raise ValueError('Redirected exclusion configuration')
    if optional and not path.exists():
        return ''
    with path.open('rb') as stream:
        if not stat.S_ISREG(os.fstat(stream.fileno()).st_mode):
            raise ValueError('Configuration is not a regular file')
        data = stream.read(LIMIT + 1)
    if len(data) > LIMIT or b'\0' in data:
        raise ValueError('Invalid exclusion configuration size or content')
    return data.decode('utf-8')


def publish(path, body):
    if len(body.encode('utf-8')) > LIMIT:
        raise ValueError('Exclusion configuration exceeds limit')
    mode = stat.S_IMODE(path.stat().st_mode) if path.exists() else 0o644
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(mode='w', encoding='utf-8', dir=path.parent, delete=False) as stream:
            temporary = Path(stream.name)
            os.fchmod(stream.fileno(), mode)
            stream.write(body)
            stream.flush()
            os.fsync(stream.fileno())
        temporary.replace(path)
    finally:
        if temporary is not None and temporary.exists():
            temporary.unlink()


def output(argv):
    return subprocess.run(argv, check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                          text=True, timeout=30, env={'PATH': '/usr/bin', 'LC_ALL': 'C'}).stdout


def installed_targets(requested, required):
    policy = json.loads(read(Path(__file__).with_name('protected-packages.json')))
    if policy['schemaVersion'] != 1:
        raise ValueError('Unknown exclusion policy')
    packages = policy['applicationPackages'] + policy['runtimePackages'] + policy['platformPackages']
    if not 1 <= len(packages) <= 128 or len(set(packages)) != len(packages):
        raise ValueError('Invalid exclusion package list')
    if any(not isinstance(name, str) or not re.fullmatch(r'[a-z0-9][a-z0-9@._+-]{0,127}', name) for name in packages):
        raise ValueError('Invalid exclusion package identity')
    installed = set(output(['/usr/bin/pacman', '-Qq']).splitlines())
    if requested is not None:
        if not set(requested).issubset(packages) or (required and not set(requested).issubset(installed)):
            raise ValueError('Expected installed managed package missing')
        packages = requested
    return sorted(installed.intersection(packages))


def patterns(config):
    return output(['/usr/bin/pacman-conf', '--config', str(config), 'IgnorePkg']).splitlines()


def missing(targets, patterns):
    return [name for name in targets if not any(fnmatch.fnmatchcase(name, pattern) for pattern in patterns)]


def with_include(body):
    section = None
    insertion = None
    lines = body.splitlines(keepends=True)
    for index, line in enumerate(lines):
        value = line.split('#', 1)[0].strip()
        if value.startswith('[') and value.endswith(']'):
            section = value
            if value == '[options]' and insertion is None:
                insertion = index + 1
        if section == '[options]' and value.partition('=')[0].strip() == 'Include':
            if value.partition('=')[2].strip() == str(EXCLUSIONS):
                return body
    if insertion is None:
        raise ValueError('Missing pacman options section')
    if not lines[insertion - 1].endswith('\n'):
        lines[insertion - 1] += '\n'
    lines.insert(insertion, INCLUDE + '\n')
    return ''.join(lines)


def main():
    if len(sys.argv) != 5 or sys.argv[1] not in ('apply', 'verify'):
        raise ValueError('Expected operation, source, target and declared protection step')
    mode, source, target, step = sys.argv[1:]
    contract = json.loads(read(Path(__file__).with_name('contract.json')))
    if (contract['schemaVersion'] != 1 or target != contract['version'] or
            source not in contract['sources'] or step not in contract['stepPackages']):
        raise ValueError('Unsupported patch invocation')
    requested = contract['stepPackages'][step]
    targets = installed_targets(requested, required=step.startswith('protect-'))
    bodies = {path: read(path) for path in CONFIGS}
    body = read(EXCLUSIONS, optional=True)
    if mode == 'apply':
        if not EXCLUSIONS.exists():
            publish(EXCLUSIONS, '# SpatialStudio application-centre upgrade exclusions\n')
            body = read(EXCLUSIONS)
        for path, previous in bodies.items():
            updated = with_include(previous)
            if previous != updated:
                publish(path, updated)
        additions = sorted({name for config in CONFIGS for name in missing(targets, patterns(config))})
        if additions:
            publish(EXCLUSIONS, body + ('\n' if body and not body.endswith('\n') else '') +
                    'IgnorePkg = ' + ' '.join(additions) + '\n')
    for config in CONFIGS:
        if with_include(read(config)) != read(config) or missing(targets, patterns(config)):
            raise ValueError('Managed package exclusions are incomplete')
    print('Managed package exclusions verified:', len(targets))


if __name__ == '__main__':
    main()
