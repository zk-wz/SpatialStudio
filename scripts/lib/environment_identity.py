"""环境兼容身份只取版本配置，不依赖开发机生成文件的字节摘要。"""
import json
from pathlib import Path
import re
import sys


def environment_identity(root):
    root = Path(root)
    sys.path.insert(0, str(root / 'scripts/initial-software'))
    from environment_version import version_key
    selected = json.loads((root / 'versions/environment-patches.json').read_text())
    version = selected['targetVersion']
    version_key(version)
    if not selected['selectedPatches'] or selected['selectedPatches'][-1] != version:
        raise ValueError('补丁选择与目标环境版本不一致')
    manifest = json.loads((root / 'versions/manifest.json').read_text())
    base = manifest['upstream']['rootfs']['rootfsVersion']
    if not isinstance(base, str) or not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._+-]{0,79}', base):
        raise ValueError('基础镜像版本无效')
    return dict(rootfsVersion=base, environmentVersion=version)


def require_environment(value, expected):
    if any(value.get(field) != expected[field] for field in ('rootfsVersion', 'environmentVersion')):
        raise ValueError('应用供给与所选基础镜像/环境版本不匹配')
