"""Package-managed Gecko updates; no user profile or unrelated policy writes."""
import hashlib
import json
from pathlib import Path


def stage_policies(stage, lock):
    policy = lock.get('geckoPolicies')
    if policy is None:
        return
    if (not isinstance(policy, dict)
            or set(policy) != {'schemaVersion', 'path', 'policies', 'sha256'}
            or type(policy['schemaVersion']) is not int or policy['schemaVersion'] != 1
            or policy['policies'] != {'DisableAppUpdate': True}
            or type(policy['policies']['DisableAppUpdate']) is not bool
            or policy['path'] != lock['build']['installDirectory'] + '/distribution/policies.json'):
        raise ValueError('Gecko包级更新策略必须限定DisableAppUpdate及安装目录')
    content = (json.dumps({'policies': policy['policies']}, indent=2) + '\n').encode()
    if hashlib.sha256(content).hexdigest() != policy['sha256']:
        raise ValueError('Gecko包级更新策略hash不符')
    path = stage / policy['path']
    if (path.exists() or path.is_symlink()
            or not path.resolve().is_relative_to(stage.resolve())
            or any(parent.is_symlink() for parent in path.parents if parent != stage)):
        raise ValueError('Gecko包级更新策略已存在或路径越界')
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(content)
    path.chmod(0o644)
