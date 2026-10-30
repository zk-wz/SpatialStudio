#!/usr/bin/python3
"""Append package-declared defaults without reserializing unrelated user YAML."""
import fcntl
import json
import os
from pathlib import Path
import pwd
import re
import secrets
import stat
import sys

import yaml

LIMIT = 4 * 1024 * 1024
NOFOLLOW = os.O_NOFOLLOW | os.O_CLOEXEC


class ConfigError(Exception):
    pass


def append_lists(text, additions):
    root = yaml.compose(text)
    if root is None:
        root = yaml.MappingNode('tag:yaml.org,2002:map', [])
    if not isinstance(root, yaml.MappingNode) or root.flow_style:
        raise ConfigError('unsupported_mapping')
    if any(k.tag == 'tag:yaml.org,2002:merge' for k, _ in root.value):
        raise ConfigError('unsupported_merge')
    edits = []
    missing = []
    tokens = list(yaml.scan(text))
    for key, wanted in additions.items():
        found = [(k, v) for k, v in root.value if isinstance(k, yaml.ScalarNode) and k.value == key]
        if not found:
            missing.append(f'{key}: {json.dumps(wanted, ensure_ascii=False)}\n')
            continue
        if len(found) != 1:
            raise ConfigError('duplicate_key')
        k, node = found[0]
        if node.start_mark.index < k.end_mark.index:
            raise ConfigError('unsupported_alias')
        if any(isinstance(t, (yaml.AnchorToken, yaml.AliasToken))
               and k.end_mark.index <= t.start_mark.index < node.end_mark.index for t in tokens):
            raise ConfigError('unsupported_alias')
        if isinstance(node, yaml.ScalarNode) and node.tag == 'tag:yaml.org,2002:null':
            old = []
        elif isinstance(node, yaml.SequenceNode) and all(
                isinstance(v, yaml.ScalarNode) and v.tag == 'tag:yaml.org,2002:str' for v in node.value):
            old = [v.value for v in node.value]
        else:
            raise ConfigError('unsupported_list')
        values = old + [v for v in wanted if v not in old]
        if values == old:
            continue
        replacement = json.dumps(values, ensure_ascii=False)
        if node.start_mark.line > k.end_mark.line and node.start_mark.column <= k.start_mark.column:
            replacement = ' ' * (k.start_mark.column + 2 - node.start_mark.column) + replacement
        if node.end_mark.line > node.start_mark.line:
            replacement += '\n' + ' ' * node.end_mark.column
        edits.append((node.start_mark.index, node.end_mark.index, replacement))
    for start, end, value in sorted(edits, reverse=True):
        text = text[:start] + value + text[end:]
    if missing:
        text += ('\n' if text and not text.endswith('\n') else '') + ''.join(missing)
    # Validate edits before touching a user file, including unusual YAML layouts.
    yaml.compose(text)
    return text


def open_directory(home, parts):
    fd = os.open(home, os.O_RDONLY | os.O_DIRECTORY | NOFOLLOW)
    try:
        for part in parts:
            if part in ('', '.', '..'):
                raise ConfigError('unsafe_path')
            try:
                os.mkdir(part, 0o700, dir_fd=fd)
            except FileExistsError:
                pass
            child = os.open(part, os.O_RDONLY | os.O_DIRECTORY | NOFOLLOW, dir_fd=fd)
            os.close(fd)
            fd = child
        return fd
    except BaseException:
        os.close(fd)
        raise


def identity(fd, name):
    try:
        s = os.stat(name, dir_fd=fd, follow_symlinks=False)
    except FileNotFoundError:
        return None
    if not stat.S_ISREG(s.st_mode) or s.st_nlink != 1:
        raise ConfigError('unsafe_file')
    return s.st_dev, s.st_ino, s.st_size, s.st_mtime_ns, s.st_ctime_ns


def atomic_write(fd, name, content, expected=None, check_identity=False):
    temp = '.spatialdesktop-defaults-' + secrets.token_hex(12)
    out = os.open(temp, os.O_WRONLY | os.O_CREAT | os.O_EXCL | NOFOLLOW, 0o600, dir_fd=fd)
    try:
        with os.fdopen(out, 'wb') as stream:
            stream.write(content)
            stream.flush()
            os.fsync(stream.fileno())
        if check_identity and identity(fd, name) != expected:
            raise ConfigError('concurrent_change')
        os.replace(temp, name, src_dir_fd=fd, dst_dir_fd=fd)
        os.fsync(fd)
    finally:
        try:
            os.unlink(temp, dir_fd=fd)
        except FileNotFoundError:
            pass


def apply(home, policy):
    if (set(policy) != {'id', 'path', 'appendStringLists'}
            or not re.fullmatch(r'[a-z0-9][a-z0-9-]{0,63}', policy['id'])
            or not isinstance(policy['appendStringLists'], dict)
            or not 0 < len(policy['appendStringLists']) <= 8):
        raise ConfigError('invalid_policy')
    for key, values in policy['appendStringLists'].items():
        if (not re.fullmatch(r'[A-Za-z][A-Za-z0-9_]{0,63}', key)
                or not isinstance(values, list) or not 0 < len(values) <= 16
                or any(not isinstance(v, str) or not re.fullmatch(r'[A-Za-z0-9_.@/-]{1,128}', v) for v in values)):
            raise ConfigError('invalid_policy')
    parts = Path(policy['path']).parts
    if Path(policy['path']).is_absolute() or not parts or parts[0] != '.config':
        raise ConfigError('unsafe_path')
    fd = open_directory(home, parts[:-1])
    try:
        lock = os.open('.spatialdesktop-defaults.lock', os.O_WRONLY | os.O_CREAT | NOFOLLOW, 0o600, dir_fd=fd)
        try:
            if not stat.S_ISREG(os.fstat(lock).st_mode) or os.fstat(lock).st_nlink != 1:
                raise ConfigError('unsafe_lock')
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            name = parts[-1]
            marker = '.spatialdesktop-defaults-' + policy['id']
            before = identity(fd, name)
            if before is not None and identity(fd, marker) is not None:
                return 'preserved'
            text = ''
            if before is not None:
                inp = os.open(name, os.O_RDONLY | os.O_NONBLOCK | NOFOLLOW, dir_fd=fd)
                with os.fdopen(inp, 'rb') as stream:
                    raw = stream.read(LIMIT + 1)
                if len(raw) > LIMIT:
                    raise ConfigError('oversized_config')
                text = raw.decode('utf-8')
            updated = append_lists(text, policy['appendStringLists'])
            if identity(fd, name) != before:
                raise ConfigError('concurrent_change')
            if updated != text or before is None:
                atomic_write(fd, name, updated.encode('utf-8'), expected=before, check_identity=True)
            atomic_write(fd, marker, b'1\n')
            return 'initialized'
        finally:
            os.close(lock)
    finally:
        os.close(fd)


def main():
    if len(sys.argv) != 3 or sys.argv[1] not in ('--install', '--user'):
        raise ConfigError('invalid_arguments')
    policy = json.loads(Path(sys.argv[2]).read_text())
    if sys.argv[1] == '--install':
        user = pwd.getpwnam('spatialdesktop')
        if user.pw_uid != 1000 or user.pw_dir != '/home/spatialdesktop':
            raise ConfigError('invalid_user')
        os.execv('/usr/bin/timeout', ['timeout', '30', '/usr/bin/runuser', '-u', user.pw_name, '--',
                 '/usr/bin/env', '-i', 'HOME=' + user.pw_dir, 'USER=' + user.pw_name,
                 'LOGNAME=' + user.pw_name, 'PATH=/usr/bin:/bin', '/usr/bin/python3',
                 os.path.abspath(__file__), '--user', sys.argv[2]])
    if os.getuid() != 1000:
        raise ConfigError('invalid_user')
    print('user-defaults: ' + apply(os.environ['HOME'], policy))


if __name__ == '__main__':
    try:
        main()
    except Exception:
        # Parser and OS messages can contain credentials or private paths.
        print('user-defaults: configuration initialization failed', file=sys.stderr)
        sys.exit(1)
