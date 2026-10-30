"""Package-owned, bounded YAML defaults; never execute recipe-provided commands."""
import json
from pathlib import Path
import re

from recipes import digest

SCRIPT = Path(__file__).with_name('user-defaults.py')
DEPENDENCIES = ['python', 'python-yaml', 'util-linux', 'coreutils']


def validate_defaults(lock):
    policy = lock.get('userDefaults')
    if policy is None:
        return
    if (not isinstance(policy, dict)
            or set(policy) != {'schemaVersion', 'scriptSha256', 'id', 'path', 'appendStringLists'}
            or type(policy['schemaVersion']) is not int or policy['schemaVersion'] != 1
            or policy['scriptSha256'] != digest(SCRIPT)
            or not isinstance(policy['id'], str) or not re.fullmatch(r'[a-z0-9][a-z0-9-]{0,63}', policy['id'])
            or not isinstance(policy['path'], str)
            or not re.fullmatch(r'\.config/(?:[A-Za-z0-9_-]+/){1,4}[A-Za-z0-9_.-]+\.yaml', policy['path'])
            or any(p in ('.', '..') for p in Path(policy['path']).parts)
            or not isinstance(policy['appendStringLists'], dict)
            or not 0 < len(policy['appendStringLists']) <= 8):
        raise ValueError('用户默认配置策略无效或脚本漂移')
    for key, values in policy['appendStringLists'].items():
        if (not re.fullmatch(r'[A-Za-z][A-Za-z0-9_]{0,63}', key)
                or not isinstance(values, list) or not 0 < len(values) <= 16
                or any(not isinstance(v, str) or not re.fullmatch(r'[A-Za-z0-9_.@/-]{1,128}', v) for v in values)
                or len(set(values)) != len(values)):
            raise ValueError('用户默认配置只能追加有界字符串列表')
    if not set(DEPENDENCIES).issubset(lock['build']['depends']):
        raise ValueError('用户默认配置缺少显式运行依赖')


def stage_defaults(stage, app, lock):
    validate_defaults(lock)
    policy = lock.get('userDefaults')
    if policy is None:
        return
    package = app['packageName']
    if not re.fullmatch(r'[a-z0-9][a-z0-9-]*', package):
        raise ValueError('默认配置包身份无效')
    helper = stage / 'usr/lib' / package / 'spatialdesktop-user-defaults'
    data = stage / 'usr/share' / package / 'spatialdesktop-user-defaults.json'
    hook = stage / 'usr/share/libalpm/hooks' / f'95-{package}-user-defaults.hook'
    for path in (helper, data, hook):
        if path.exists() or path.is_symlink() or not path.parent.resolve().is_relative_to(stage.resolve()):
            raise ValueError('默认配置文件已存在或越界')
        path.parent.mkdir(parents=True, exist_ok=True)
    helper.write_bytes(SCRIPT.read_bytes())
    helper.chmod(0o755)
    data.write_text(json.dumps({k: policy[k] for k in ('id', 'path', 'appendStringLists')}, indent=2) + '\n')
    hook.write_text(f'''[Trigger]
Operation = Install
Operation = Upgrade
Type = Package
Target = {package}

[Action]
Description = Initialize application user defaults once
When = PostTransaction
Depends = python
Depends = python-yaml
Depends = util-linux
Depends = coreutils
Exec = /usr/bin/python3 /usr/lib/{package}/spatialdesktop-user-defaults --install /usr/share/{package}/spatialdesktop-user-defaults.json
''')
